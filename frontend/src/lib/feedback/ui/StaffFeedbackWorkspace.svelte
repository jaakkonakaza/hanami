<script lang="ts">
	import { onDestroy, untrack } from 'svelte';
	import { SvelteURLSearchParams } from 'svelte/reactivity';
	import { browser } from '$app/env';
	import { goto, pushState } from '$app/navigation';
	import { page } from '$app/state';
	import ConfirmDialog from '$lib/components/ConfirmDialog.svelte';
	import type {
		StaffFeedbackData,
		StaffFeedbackCourse,
		StaffFeedbackStudent
	} from '$lib/feedback/model/staff-feedbacks';
	import {
		EMPTY_STAFF_FEEDBACK_DATA,
		IDLE_STUDENT_POINTS,
		toStaffFeedbackDocuments,
		toStaffFeedbackStudent
	} from '$lib/feedback/model/staff-feedbacks';
	import type { StaffFeedbackServices } from '$lib/feedback/model/staff-feedback-services';
	import { StaffFeedbackSearchState } from '$lib/feedback/model/staff-feedback-search.svelte';
	import { MAX_STUDENT_SEARCH_LIMIT } from '$lib/course/student-search';
	import { StaffFeedbackSelectionState } from '$lib/feedback/model/staff-feedback-selection.svelte';
	import { StaffFeedbackDeletionState } from '$lib/feedback/model/staff-feedback-deletion.svelte';
	import { StaffDocumentPageState } from '$lib/feedback/model/staff-document-page.svelte';
	import { MobileSwitcherState } from '$lib/feedback/model/mobile-switcher.svelte';
	import StaffDocumentList from '$lib/feedback/ui/StaffDocumentList.svelte';
	import StaffFeedbackMobileSwitcher from '$lib/feedback/ui/StaffFeedbackMobileSwitcher.svelte';
	import StaffStudentDetails from '$lib/feedback/ui/StaffStudentDetails.svelte';
	import StaffStudentList from '$lib/feedback/ui/StaffStudentList.svelte';
	import type { StaffFeedbackNavbarLiveController } from '$lib/navbar/workspace-navbar';
	import { useWorkspaceNavbarController } from '$lib/navbar/workspace-navbar-context.svelte';
	import { m } from '$lib/paraglide/messages';
	import { getToastState } from '$lib/stores/toast.svelte';
	import { debounced } from '$lib/utils/debounce';
	import { handleShortcut, shortcuts } from '$lib/utils/keyboard-shortcuts';
	import { pageTitle } from '$lib/utils/page-title';
	import { cn } from '$lib/utils/tailwind';
	import { rebaseAplusUrl } from '$lib/aplus/url';
	import { getScrollRegion } from '$lib/workspace/scroll-region.svelte';
	import ScrollRegion from '$lib/workspace/ScrollRegion.svelte';
	import { getViewport } from '$lib/workspace/viewport.svelte';
	import FeedbackWorkspaceSkeleton from './FeedbackWorkspaceSkeleton.svelte';
	import RevisionConflictAlert from '$lib/components/RevisionConflictAlert.svelte';

	let {
		course,
		staff,
		services,
		rosterPending = false
	}: {
		course: StaffFeedbackCourse;
		staff?: StaffFeedbackData | null;
		services: StaffFeedbackServices;
		rosterPending?: boolean;
	} = $props();
	const toast = getToastState();

	function getStaff(): StaffFeedbackData {
		return staff ?? EMPTY_STAFF_FEEDBACK_DATA;
	}

	const initialCourseId = untrack(() => course.id);
	const initialServices = untrack(() => services);
	const students = $derived(getStaff().students.map(toStaffFeedbackStudent));
	const studentsById = $derived(new Map(students.map((student) => [String(student.id), student])));
	const tagsBySlug = $derived(new Map(getStaff().userTags.map((tag) => [tag.slug, tag])));
	const initialStaff = untrack(getStaff);
	const initialDocumentStudentId = untrack(() => {
		const raw = page.url.searchParams.get('student');
		const parsed = Number(raw);
		return raw !== null && Number.isSafeInteger(parsed) && parsed > 0 ? parsed : null;
	});
	const documentPage = new StaffDocumentPageState(
		initialCourseId,
		{
			items: initialStaff.documents,
			nextCursor: initialStaff.documentNextCursor
		},
		initialServices.loadDocuments,
		initialDocumentStudentId
	);
	const documents = $derived(
		toStaffFeedbackDocuments(documentPage.items, studentsById, m.students_untitled())
	);
	const basePath = $derived(`/${course.slug}/feedbacks`);
	const title = $derived(pageTitle(m.course_tab_feedbacks(), course.name));
	const baseFilterSlugs = $derived([...getStaff().filters.languages, ...getStaff().filters.tags]);

	const urlStudentId = $derived.by(() => {
		const raw = page.url.searchParams.get('student');
		const parsed = Number(raw);
		return raw !== null && Number.isInteger(parsed) && parsed > 0 ? parsed : null;
	});
	const externalStudentId = $derived<number | null>(
		browser ? (page.state.selectedStudentId ?? urlStudentId) : urlStudentId
	);
	const selection = new StaffFeedbackSelectionState(
		untrack(() => externalStudentId),
		(studentId) => {
			if (!browser) return;
			pushState(studentId === null ? basePath : `${basePath}?student=${studentId}`, {
				selectedStudentId: studentId ?? undefined
			});
		}
	);
	const search = new StaffFeedbackSearchState(
		initialCourseId,
		() => getStaff().activeTags,
		() => getStaff().total,
		initialServices
	);
	const resolvedStudentsById = $derived(
		new Map([
			...documents.map((document) => [String(document.student.id), document.student] as const),
			...search.results.map((student) => [String(student.id), student] as const),
			...studentsById
		])
	);
	const deletion = new StaffFeedbackDeletionState(initialCourseId, initialServices.deleteDocument);
	const mobileSwitcher = new MobileSwitcherState();
	const scrollRegion = getScrollRegion();
	const viewport = getViewport();

	$effect(() => selection.synchronize(externalStudentId));

	const selectedStudent = $derived<StaffFeedbackStudent | null>(
		selection.selected(resolvedStudentsById)
	);
	const visibleStudents = $derived(search.visible(students, selectedStudent));
	const selectedStudentPoints = $derived(
		selectedStudent ? search.pointsFor(selectedStudent.id) : IDLE_STUDENT_POINTS
	);
	let deleteReturnFocus = $state<HTMLButtonElement | null>(null);
	let studentList = $state<StaffStudentList>();
	let documentList: StaffDocumentList;
	let switcherBar: HTMLDivElement | undefined;
	let focusFrame = 0;

	function scheduleFocus(task: () => void) {
		cancelAnimationFrame(focusFrame);
		focusFrame = requestAnimationFrame(() => {
			focusFrame = 0;
			task();
		});
	}

	$effect(() => {
		if (browser && selectedStudent) void search.loadPoints(selectedStudent.id);
	});
	$effect(() => {
		const studentId = selectedStudent?.id ?? null;
		// A URL-seeded filter must outlive a roster that cannot resolve the student yet (still
		// streaming, or missing the student); reloading with a null filter here would discard the
		// server-filtered first page.
		const urlSeededFilter =
			studentId === null &&
			externalStudentId !== null &&
			externalStudentId === documentPage.studentId;
		if (!urlSeededFilter) void documentPage.filterByStudent(studentId);
	});

	function showStudentDocuments(student: StaffFeedbackStudent) {
		selection.showDocuments(student);
	}

	function selectStudent(student: StaffFeedbackStudent) {
		selection.toggle(student);
	}

	async function openStudentDocuments(student: StaffFeedbackStudent) {
		showStudentDocuments(student);
		await documentPage.filterByStudent(student.id);
		scheduleFocus(() => documentList?.focusFirstRow());
	}

	function clearSelection() {
		selection.clear();
	}

	function toggleTagFilter(tag: string) {
		const activeTags = getStaff().activeTags.includes(tag)
			? getStaff().activeTags.filter((activeTag) => activeTag !== tag)
			: [...getStaff().activeTags, tag];
		const params = new SvelteURLSearchParams();
		if (activeTags.length === 0) params.set('tag', '');
		else activeTags.forEach((activeTag) => params.append('tag', activeTag));
		search.clear();
		search.resetLoadedStudents();
		void initialServices.saveFilterTags(activeTags).catch(() => {
			toast.error(m.toast_save_failed_title(), m.toast_save_failed_body());
		});
		void goto(`${basePath}?${params}`, { keepFocus: true });
	}

	function focusSearchInput() {
		selection.mobilePane = 'students';
		resetSwitcher(true);
		scheduleFocus(() => studentList?.focusSearch());
	}

	function focusSelectedStudent(student: StaffFeedbackStudent) {
		selection.mobilePane = 'students';
		resetSwitcher(true);
		scheduleFocus(() => studentList?.focusStudent(student.id));
	}

	function handleWindowKeydown(event: KeyboardEvent) {
		handleShortcut(event, shortcuts.switchStudent, focusSearchInput);
	}

	async function confirmDelete() {
		const documentId = deletion.target?.docId;
		const result = await deletion.confirm();
		if (!result.ok && !result.conflict) toast.error(m.students_delete_failed(), result.detail);
		else if (result.ok && documentId) documentPage.remove(documentId);
	}

	function selectedStudentAplusUrl(): string | null {
		if (!selectedStudent?.participantPageUrl) return null;
		return rebaseAplusUrl(getStaff().aplusUrl ?? '', selectedStudent.participantPageUrl);
	}

	const settleSwitcher = debounced(() => {
		if (!switcherBar) return;
		mobileSwitcher.settle(switcherBar.offsetHeight);
		applySwitcherOffset(true);
	}, 160);

	/** The bar is a flex row, so sliding it up with a negative margin reclaims its space for the
	 *  list below. Nothing downstream needs to know its height. */
	function applySwitcherOffset(settle: boolean) {
		if (!switcherBar) return;
		const offset = mobileSwitcher.offset;
		const animate = settle && !window.matchMedia('(prefers-reduced-motion: reduce)').matches;
		switcherBar.style.transition = animate ? 'margin-top 200ms ease-out' : 'none';
		switcherBar.style.marginTop = `${-offset}px`;
		switcherBar.inert = offset >= switcherBar.offsetHeight;
	}

	function resetSwitcher(settle: boolean) {
		mobileSwitcher.reset(scrollRegion?.node?.scrollTop ?? 0);
		applySwitcherOffset(settle);
	}

	function onRegionScroll() {
		const root = scrollRegion?.node;
		if (!root || !switcherBar) return;
		if (
			!mobileSwitcher.scroll(
				root.scrollTop,
				root.scrollHeight - root.clientHeight,
				switcherBar.offsetHeight,
				viewport.medium
			)
		) {
			return;
		}
		applySwitcherOffset(false);
		settleSwitcher();
	}

	$effect(() => {
		const node = scrollRegion?.node;
		resetSwitcher(false);
		node?.addEventListener('scroll', onRegionScroll, { passive: true });
		return () => {
			node?.removeEventListener('scroll', onRegionScroll);
			settleSwitcher.cancel();
		};
	});

	onDestroy(() => {
		search.dispose();
		documentPage.dispose();
		settleSwitcher.cancel();
		if (focusFrame) cancelAnimationFrame(focusFrame);
	});

	const navbarController: StaffFeedbackNavbarLiveController = {
		kind: 'staff-feedback',
		get selectedStudentId() {
			return selectedStudent?.id ?? externalStudentId;
		},
		get selectedStudentName() {
			return selectedStudent?.name;
		},
		clearStudent: () => clearSelection()
	};
	useWorkspaceNavbarController(navbarController);
</script>

<svelte:head><title>{title}</title></svelte:head>
<svelte:window onkeydown={handleWindowKeydown} />

<div
	class="max-w-8xl mx-auto w-full px-4 text-surface-900 md:flex md:min-h-0 md:flex-1 md:flex-col md:overflow-hidden md:px-6 md:pt-3 md:pb-6"
	aria-busy={rosterPending}
>
	{#if deletion.conflicted}
		<div class="mb-4">
			<RevisionConflictAlert onreload={() => window.location.reload()} />
		</div>
	{/if}
	<div
		bind:this={switcherBar}
		class="z-20 -mx-4 shrink-0 bg-surface-50-950 px-4 pt-3 pb-3 md:hidden"
	>
		<StaffFeedbackMobileSwitcher
			value={selection.mobilePane}
			onchange={(pane) => (selection.mobilePane = pane)}
		/>
	</div>
	<div
		class="grid grid-cols-1 gap-6 md:min-h-0 md:flex-1 md:grid-cols-[minmax(16rem,20rem)_1fr] md:overflow-hidden"
	>
		<section
			class={cn(
				'flex-col md:h-full md:overflow-hidden md:rounded-xl md:bg-surface-100/50 dark:md:bg-surface-900/30',
				selection.mobilePane === 'students' ? 'flex' : 'hidden md:flex'
			)}
		>
			{#if rosterPending}
				<FeedbackWorkspaceSkeleton />
			{:else}
				<StaffStudentList
					bind:this={studentList}
					students={visibleStudents}
					total={getStaff().total}
					query={search.query}
					isSearching={search.isSearching}
					hasSearchError={search.hasError}
					{selectedStudent}
					userTags={getStaff().userTags}
					{baseFilterSlugs}
					activeTags={getStaff().activeTags}
					loadingAll={search.loadingAll}
					canShowAll={!search.query &&
						!search.allStudents &&
						students.length < getStaff().total &&
						getStaff().total <= MAX_STUDENT_SEARCH_LIMIT}
					searchRequired={!search.query && getStaff().total > MAX_STUDENT_SEARCH_LIMIT}
					pointsForStudent={(studentId) => search.pointsFor(studentId)}
					onquery={(value) => search.update(value)}
					onclearSearch={() => search.clear()}
					ontoggleTag={toggleTagFilter}
					onshowAll={() => void search.showAll()}
					onretry={() => (search.query ? search.update(search.query) : void search.showAll())}
					onselect={selectStudent}
					onopenDocuments={openStudentDocuments}
					onloadPoints={(studentId) => void search.loadPoints(studentId)}
				/>
			{/if}
		</section>
		<section
			class={cn(
				'min-w-0 flex-col md:min-h-0 md:overflow-hidden',
				selection.mobilePane === 'documents' ? 'flex' : 'hidden md:flex'
			)}
		>
			{#if selectedStudent}
				<StaffStudentDetails
					student={selectedStudent}
					points={selectedStudentPoints}
					{tagsBySlug}
					activeTags={getStaff().activeTags}
					aplusUrl={selectedStudentAplusUrl()}
					onclear={clearSelection}
					ontoggleTag={toggleTagFilter}
				/>
			{/if}
			<ScrollRegion class="max-md:flex-none max-md:overflow-y-visible max-md:overscroll-auto">
				<StaffDocumentList
					bind:this={documentList}
					{documents}
					{selectedStudent}
					sortKey={documentPage.sortKey}
					sortDirection={documentPage.sortDirection}
					loading={documentPage.loading}
					hasMore={documentPage.nextCursor !== null}
					hasLoadError={documentPage.hasError}
					{basePath}
					onopen={(document) => void goto(`${basePath}/${document.docId}`)}
					oncreate={(student) => void goto(`${basePath}/new?student=${student.id}`)}
					onselectStudent={selectStudent}
					onfocusStudents={focusSelectedStudent}
					onfocusSearch={focusSearchInput}
					onsort={(key) => void documentPage.toggleSort(key)}
					onloadMore={() => void documentPage.loadMore()}
					onretry={() => void documentPage.retry()}
					ondelete={(document, trigger) => {
						deletion.open(document);
						deleteReturnFocus = trigger;
					}}
				/>
			</ScrollRegion>
		</section>
	</div>
</div>

{#if deletion.target}
	<ConfirmDialog
		title={m.students_delete_confirm_title()}
		description={m.students_delete_confirm_body({ title: deletion.target.title })}
		confirmLabel={m.common_delete()}
		danger
		busy={deletion.deleting}
		returnFocus={deleteReturnFocus}
		onconfirm={() => void confirmDelete()}
		onclose={() => deletion.close()}
	/>
{/if}
