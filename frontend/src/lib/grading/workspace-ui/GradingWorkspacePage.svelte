<script lang="ts">
	import { replaceState } from '$app/navigation';
	import { browser } from '$app/env';
	import { page } from '$app/state';
	import { onMount, tick, untrack } from 'svelte';
	import { handleShortcut, shortcuts } from '$lib/utils/keyboard-shortcuts';
	import type { GradingWorkspaceNavbarLiveController } from '$lib/navbar/workspace-navbar';
	import { useWorkspaceNavbarController } from '$lib/navbar/workspace-navbar-context.svelte';
	import { m } from '$lib/paraglide/messages';
	import { getToastState } from '$lib/stores/toast.svelte';
	import GradingWorkspace from '$lib/grading/workspace-ui/GradingWorkspace.svelte';
	import GradingStudentSwitcher from '$lib/grading/workspace-ui/GradingStudentSwitcher.svelte';
	import { loadGradingQueue, loadStudent, sendReadyPage } from '$lib/grading/grading.remote';
	import { assessmentWasRecorded } from '$lib/grading/assessment-send-result';
	import {
		processReadyAssessmentPages,
		type AssessmentBatchSummary
	} from '$lib/grading/ready-assessment-pages';
	import type { ExerciseScope, GradingQueue, GradingQueueEntry } from '$lib/grading/queue';
	import {
		submissionArchiveUrl as archiveUrlFor,
		type InitialGradingStudent
	} from '$lib/grading/workspace';
	import type { Rubric } from '$lib/grading/rubric-model';
	import type { Week } from '$lib/course/model/progress';
	import type { Me } from '$lib/auth/session';
	import { pageTitle } from '$lib/utils/page-title';
	import { languagesOf, queueEntryName, type AssessmentStatus } from '$lib/grading/queueEntry';
	import { rebaseAplusUrl } from '$lib/aplus/url';
	import {
		preferredRubricLanguage,
		rubricLanguages,
		type RubricLanguage
	} from '$lib/grading/rubric';
	import GradingWorkspaceSkeleton from './GradingWorkspaceSkeleton.svelte';
	import { workspaceRubricForStudent } from './workspace-rubric';
	import { mountReady, type MountCandidates } from './workspace-mount';
	import type { PublicationSettlement } from './assessment-state.svelte';
	import RegionLoadError from '$lib/components/RegionLoadError.svelte';
	import EmptyState from '$lib/components/EmptyState.svelte';
	import { gradingWorkspaceLoadKey } from '$lib/navigation/load-keys';
	import type { StreamedRegion, StreamedRegionSource } from '$lib/navigation/streamed-region';
	import { mountedBatchPageSettlement, mountedBatchPreparation } from './batch-publication';
	import {
		PreparedStudentCache,
		type PreparedStudentLoadResult
	} from './prepared-student-cache.svelte';
	import { WorkspaceQueueController } from './workspace-queue-controller.svelte';
	import { getViewport } from '$lib/workspace/viewport.svelte';

	type GradingWorkspacePageData = {
		course: {
			id: number;
			slug: string;
			name: string;
			role: 'STUDENT' | 'ASSISTANT' | 'TEACHER';
			languages: string[];
		} | null;
		lang: string;
		currentRubric: Rubric | null;
		currentRubricRevision: number | null;
		queue: GradingQueue | null;
		scope: ExerciseScope | null;
		weeks: Week[];
		initialStudent: StreamedRegionSource<InitialGradingStudent | null>;
		layout: {
			columnLeftPercent: number;
			filesPercent: number;
			asideWidth: number;
			rubricOpen: boolean;
			libraryOpen: boolean | null;
		};
		aplusUrl?: string | null;
		/** Required, not optional: an absent grader silently hides an assistant's own students. */
		me: Me | null;
	};
	let { data }: { data: GradingWorkspacePageData } = $props();
	const toast = getToastState();
	const viewport = getViewport();
	let rubricOpen = $state(untrack(() => data.layout.rubricOpen));
	/** Without a stored preference, tablets start with the library collapsed so the code column keeps a usable width. */
	let libraryOpen = $state(
		untrack(() => data.layout.libraryOpen ?? !(viewport.medium && !viewport.wide))
	);

	const course = $derived(data.course!);
	const currentRubric = $derived(data.currentRubric);
	const lang = $derived(data.lang);
	const exerciseId = $derived(data.queue?.exerciseId ?? 0);
	const isTeacher = $derived(course?.role === 'TEACHER');

	const initialStudent = Number(page.url.searchParams.get('student'));
	const queueController = untrack(() =>
		data.queue && data.course
			? new WorkspaceQueueController(data.queue, {
					courseId: data.course.id,
					exerciseId: data.queue.exerciseId,
					anchorStudentId: initialStudent > 0 ? initialStudent : null,
					loadQueue: (input) => loadGradingQueue(input)
				})
			: null
	);
	const entries = $derived(queueController?.entries ?? []);
	const initialIdx = untrack(() =>
		entries.findIndex((entry) => entry.studentId === initialStudent)
	);
	let selectedStudentId = $state<number | null>(
		untrack(() => entries[initialIdx >= 0 ? initialIdx : 0]?.studentId ?? null)
	);
	const selectedIdx = $derived(
		selectedStudentId === null
			? -1
			: entries.findIndex((entry) => entry.studentId === selectedStudentId)
	);

	let refreshFlight: Promise<void> | null = null;
	let refreshDisposed = false;

	function refreshQueue(): Promise<void> {
		if (!browser || exerciseId <= 0 || document.hidden) return Promise.resolve();
		if (queueController?.loadingPage) return Promise.resolve();
		if (refreshFlight) return refreshFlight;
		refreshFlight = refreshQueueOnce();
		return refreshFlight;
	}

	async function refreshQueueOnce(): Promise<void> {
		const requestedExerciseId = exerciseId;
		try {
			const studentId = selectedStudentId;
			if (!queueController || studentId === null) return;
			await queueController.refresh(studentId);
			if (refreshDisposed || requestedExerciseId !== exerciseId) return;
		} finally {
			refreshFlight = null;
		}
	}

	onMount(() => {
		const interval = window.setInterval(() => void refreshQueue(), 30_000);
		const refreshOnFocus = () => void refreshQueue();
		window.addEventListener('focus', refreshOnFocus);
		return () => {
			refreshDisposed = true;
			queueController?.dispose();
			window.clearInterval(interval);
			window.removeEventListener('focus', refreshOnFocus);
		};
	});
	let rubricLang = $state<RubricLanguage>(
		untrack(() =>
			data.currentRubric
				? preferredRubricLanguage(
						data.currentRubric,
						entries[selectedIdx] ? languagesOf(entries[selectedIdx]) : [],
						data.lang,
						data.course?.languages
					)
				: data.lang
		)
	);
	let initialStepRaw = $state<string | null>(page.url.searchParams.get('step'));
	let workspace = $state<GradingWorkspace | null>(null);
	let switchingStudent = $state(false);
	const preparedStudents = new PreparedStudentCache();

	function discardPreparedStudent(studentId: number) {
		preparedStudents.discardReady(studentId);
	}

	const initialStudentSource = untrack(() => data.initialStudent);
	// Raw on purpose: the row flows into seed(), whose structuredClone throws DataCloneError on
	// deep state proxies. Reassignment stays reactive.
	let initialRegionStudent = $state.raw<InitialGradingStudent | null>(
		initialStudentSource.result?.ok ? initialStudentSource.result.value : null
	);
	let initialRegionSettled = $state(initialStudentSource.result !== null);
	/** The page-load row answers for one mount only; a later selection must load a fresh one. */
	let initialRegionConsumed = false;
	$effect(() => {
		const source = data.initialStudent;
		if (source === initialStudentSource && source.result) return;
		if (source.result) {
			if (source.result.ok && source.result.value) initialRegionStudent = source.result.value;
			initialRegionSettled = true;
			return;
		}
		void source.promise.then((region) => {
			if (untrack(() => data.initialStudent) !== source) return;
			if (region.ok && region.value) initialRegionStudent = region.value;
			initialRegionSettled = true;
		});
	});

	function mountCandidates(entry: GradingQueueEntry): MountCandidates {
		return {
			prepared: preparedStudents.get(entry.studentId),
			pageLoad: initialRegionConsumed ? null : initialRegionStudent
		};
	}

	/**
	 * Latched per student so the mounted workspace never flips back to a skeleton when prepared data
	 * is discarded or the status changes live.
	 */
	// Raw on purpose, like initialRegionStudent: the student row flows into seed(), whose
	// structuredClone throws DataCloneError on deep state proxies. Reassignment stays reactive.
	let mountDecision = $state.raw<{
		studentId: number;
		student: InitialGradingStudent | null;
	} | null>(null);
	let sentMountFailed = $state(false);

	function applyMount(entry: GradingQueueEntry, student: InitialGradingStudent | null) {
		if (student !== null && student === initialRegionStudent) initialRegionConsumed = true;
		const presented = workspaceRubricForStudent(
			student,
			currentRubric ? { rubric: currentRubric, revision: data.currentRubricRevision } : null
		);
		const storedLanguage =
			student?.status === 'ready' ? student.data.assessment?.assessment.feedbackLanguage : null;
		if (presented) {
			const available = rubricLanguages(
				presented.rubric,
				student?.status === 'ready' && student.data.assessment?.status === 'SENT'
					? undefined
					: course.languages
			);
			rubricLang =
				storedLanguage && available.includes(storedLanguage)
					? storedLanguage
					: preferredRubricLanguage(
							presented.rubric,
							languagesOf(entry),
							lang,
							student?.status === 'ready' && student.data.assessment?.status === 'SENT'
								? undefined
								: course.languages
						);
		}
		mountDecision = { studentId: entry.studentId, student };
	}

	// Mounting during init rather than only in the effect below lets a grace-settled page load
	// server-render the workspace; the effect would leave SSR on the skeleton.
	untrack(() => {
		const entry = entries[selectedIdx];
		if (!initialRegionSettled || !entry) return;
		const decision = mountReady(entry, mountCandidates(entry));
		if (decision.kind === 'mount') applyMount(entry, decision.student);
	});

	$effect(() => {
		const entry = entries[selectedIdx];
		if (!initialRegionSettled || !entry || mountDecision?.studentId === entry.studentId) return;
		const decision = mountReady(entry, mountCandidates(entry));
		if (decision.kind === 'load') {
			if (!untrack(() => sentMountFailed)) {
				void loadPreparedStudent(entry, false).then((outcome) => {
					if (outcome === 'failed') sentMountFailed = true;
				});
			}
			return;
		}
		untrack(() => applyMount(entry, decision.student));
	});

	const mountedRubricVersion = $derived(
		workspaceRubricForStudent(
			mountDecision?.student ?? null,
			currentRubric ? { rubric: currentRubric, revision: data.currentRubricRevision } : null
		)
	);
	const mountedRubric = $derived(mountedRubricVersion?.rubric ?? null);
	const mountedRubricRevision = $derived(mountedRubricVersion?.revision ?? undefined);
	const mountedAssessment = $derived(
		mountDecision?.student?.status === 'ready' ? mountDecision.student.data.assessment : null
	);
	const availableRubricLanguages = $derived(
		mountedRubric
			? rubricLanguages(
					mountedRubric,
					mountedAssessment?.status === 'SENT' ? undefined : course.languages
				)
			: []
	);
	const title = $derived(pageTitle(mountedRubric?.title, m.grading_index_title()));

	function retrySentMount() {
		sentMountFailed = false;
		const entry = entries[selectedIdx];
		if (!entry) return;
		void loadPreparedStudent(entry, true).then((loaded) => {
			if (loaded === 'failed') sentMountFailed = true;
		});
	}

	onMount(() => {
		if (page.url.searchParams.has('archiveError')) {
			toast.error(m.grading_archive_failed());
			const url = new URL(page.url);
			url.searchParams.delete('archiveError');
			window.history.replaceState(window.history.state, '', url);
		}
	});

	async function loadPreparedStudent(
		entry: GradingQueueEntry,
		reportFailure: boolean
	): Promise<PreparedStudentLoadResult> {
		const scope = data.scope;
		if (!scope) return 'failed';
		const result = await preparedStudents.load(
			{ studentId: entry.studentId, submissionId: entry.submissionId },
			async () => {
				const result = await loadStudent({
					courseId: course.id,
					exerciseId,
					studentId: entry.studentId,
					submissionId: entry.submissionId,
					weekId: scope.weekId,
					module: scope.module,
					filename: scope.submittableFileNames[0] ?? 'submission'
				});
				return {
					studentId: entry.studentId,
					submissionId: entry.submissionId,
					status: 'ready',
					data: {
						assessment: result.assessment,
						submission: result.submission,
						lockedByOtherGrader: result.lockedByOtherGrader
					},
					initialFiles: result.initialFiles
				};
			}
		);
		if (result === 'failed' && reportFailure) toast.error(m.pages_load_error());
		return result;
	}

	function warmStudent(idx: number) {
		const entry = entries[idx];
		if (entry && !preparedStudents.hasLoading) void loadPreparedStudent(entry, false);
	}

	async function select(idx: number): Promise<boolean> {
		if (idx < 0 || idx >= entries.length) return false;
		if (entries[idx].studentId === selectedStudentId) return true;
		if (switchingStudent) return false;
		switchingStudent = true;
		try {
			const studentId = entries[idx].studentId;
			if ((await loadPreparedStudent(entries[idx], true)) !== 'ready') return false;
			if (workspace && !(await workspace.flush())) {
				discardPreparedStudent(studentId);
				return false;
			}
			idx = entries.findIndex((entry) => entry.studentId === studentId);
			if (idx < 0) {
				discardPreparedStudent(studentId);
				return false;
			}
			const decision = mountReady(entries[idx], mountCandidates(entries[idx]));
			if (decision.kind === 'mount') applyMount(entries[idx], decision.student);
			else mountDecision = null;
			sentMountFailed = false;
			selectedStudentId = studentId;
			initialStepRaw = null;
			const url = new URL(page.url);
			url.searchParams.set('student', String(entries[idx].studentId));
			url.searchParams.delete('step');
			replaceState(url, page.state);
			await tick();
			discardPreparedStudent(studentId);
			return true;
		} finally {
			switchingStudent = false;
		}
	}

	function onEntryUpdate(idx: number, status: AssessmentStatus, points: number | null) {
		const entry = entries[idx];
		if (!entry) return;
		queueController?.updateEntry(entry.studentId, {
			assessmentStatus: status,
			assessmentPoints: points
		});
	}

	async function selectVisible(offset: number) {
		if (!queueController) return;
		const currentStudentId = selectedStudentId;
		let targetIdx = selectedIdx + offset;
		if (targetIdx < 0 && queueController.canMovePrevious) {
			if (!(await queueController.extend('previous'))) {
				if (queueController.loadFailed) toast.error(m.pages_load_error());
				return;
			}
			const current = entries.findIndex((entry) => entry.studentId === currentStudentId);
			targetIdx = current - 1;
		} else if (targetIdx >= entries.length && queueController.canMoveNext) {
			if (!(await queueController.extend('next'))) {
				if (queueController.loadFailed) toast.error(m.pages_load_error());
				return;
			}
			const current = entries.findIndex((entry) => entry.studentId === currentStudentId);
			targetIdx = current + 1;
		}
		if (targetIdx >= 0 && targetIdx < entries.length) void select(targetIdx);
	}

	function warmVisible(offset: number) {
		const idx = selectedIdx + offset;
		if (idx >= 0 && idx < entries.length) warmStudent(idx);
	}

	function warmStudentId(studentId: number) {
		const idx = entries.findIndex((entry) => entry.studentId === studentId);
		if (idx >= 0) warmStudent(idx);
	}

	async function selectStudent(studentId: number): Promise<boolean> {
		const existing = entries.findIndex((entry) => entry.studentId === studentId);
		if (existing >= 0) return await select(existing);
		if (!queueController || switchingStudent) return false;
		switchingStudent = true;
		try {
			const preparedPage = await queueController.prepareAnchor(studentId);
			if (!preparedPage) {
				if (queueController.loadFailed) toast.error(m.pages_load_error());
				return false;
			}
			const target = preparedPage.page.entries[preparedPage.index];
			if (!target || (await loadPreparedStudent(target, true)) !== 'ready') return false;
			if (workspace && !(await workspace.flush())) {
				discardPreparedStudent(studentId);
				return false;
			}
			const committedIdx = queueController.commitAnchor(preparedPage);
			const committedEntry = entries[committedIdx];
			if (!committedEntry) return false;
			const decision = mountReady(committedEntry, mountCandidates(committedEntry));
			if (decision.kind === 'mount') applyMount(committedEntry, decision.student);
			else mountDecision = null;
			sentMountFailed = false;
			selectedStudentId = studentId;
			initialStepRaw = null;
			const url = new URL(page.url);
			url.searchParams.set('student', String(studentId));
			url.searchParams.delete('step');
			replaceState(url, page.state);
			await tick();
			discardPreparedStudent(studentId);
			return true;
		} finally {
			switchingStudent = false;
		}
	}

	let switcherOpen = $state(false);

	function onWindowKeydown(event: KeyboardEvent) {
		if (event.defaultPrevented) return;
		handleShortcut(event, shortcuts.switchStudent, () => {
			if (!switchingStudent) switcherOpen = !switcherOpen;
		});
	}

	const selectedEntry = $derived(entries[selectedIdx]);
	const selectedSubmission = $derived(
		mountDecision?.student?.status === 'ready' ? mountDecision.student.data.submission : null
	);
	const submissionArchiveUrl = $derived(
		selectedEntry ? archiveUrlFor(course.slug, exerciseId, selectedEntry, selectedSubmission) : null
	);
	const submissionAplusUrl = $derived(
		selectedSubmission?.htmlUrl
			? rebaseAplusUrl(data.aplusUrl ?? '', selectedSubmission.htmlUrl)
			: null
	);
	const submissionFeedback = $derived(
		selectedSubmission?.autoFeedback?.trim() ? selectedSubmission.autoFeedback : null
	);
	const navbarController: GradingWorkspaceNavbarLiveController = {
		kind: 'grading-workspace',
		get studentState() {
			return selectedEntry ? 'ready' : 'empty';
		},
		get studentLabel() {
			return selectedEntry ? queueEntryName(selectedEntry) : '';
		},
		get groupCount() {
			return selectedEntry?.members.length ?? 0;
		},
		get assessmentStatus() {
			return selectedEntry?.assessmentStatus ?? null;
		},
		get switchingStudent() {
			return switchingStudent;
		},
		get canMovePrevious() {
			return selectedIdx > 0 || (queueController?.canMovePrevious ?? false);
		},
		get canMoveNext() {
			return (
				(selectedIdx >= 0 && selectedIdx < entries.length - 1) ||
				(queueController?.canMoveNext ?? false)
			);
		},
		get submissionArchiveUrl() {
			return submissionArchiveUrl;
		},
		get submissionAplusUrl() {
			return submissionAplusUrl;
		},
		get submissionFeedback() {
			return submissionFeedback;
		},
		get toolsPending() {
			return mountDecision === null && selectedEntry !== undefined;
		},
		previousStudent: () => void selectVisible(-1),
		nextStudent: () => void selectVisible(1),
		warmPreviousStudent: () => warmVisible(-1),
		warmNextStudent: () => warmVisible(1),
		openStudentSwitcher: () => {
			if (!switchingStudent) switcherOpen = true;
		}
	};
	useWorkspaceNavbarController(navbarController);

	let sending = $state(false);
	let batchResults = $state<AssessmentBatchSummary | null>(null);
	let batchError = $state(false);

	async function sendReady() {
		if (sending) return;
		sending = true;
		batchResults = null;
		batchError = false;
		let mountedPrepared = false;
		let mountedReadyStudentId: number | null = null;
		let mountedResultSeen = false;
		let mountedSettlement: PublicationSettlement = 'cancelled';
		try {
			const mountedEntry = entries[selectedIdx];
			const preparation = mountedBatchPreparation(
				mountedEntry?.assessmentStatus ?? null,
				workspace !== null
			);
			if (preparation === 'publication' && workspace) {
				mountedPrepared = await workspace.preparePublication();
				if (!mountedPrepared) {
					batchError = true;
					return;
				}
				const preparedEntry = entries.find((entry) => entry.studentId === mountedEntry.studentId);
				if (preparedEntry?.assessmentStatus === 'READY') {
					mountedReadyStudentId = mountedEntry.studentId;
				}
			} else if (preparation === 'flush' && workspace) {
				// A draft is not part of this delivery, but persist any mounted edits without making
				// an unrelated save failure block other READY rows.
				await workspace.flush();
			}
			const outcome = await processReadyAssessmentPages(
				(afterStudentId) =>
					sendReadyPage({
						courseId: course.id,
						exerciseId,
						afterStudentId
					}),
				(results) => {
					if (mountedReadyStudentId !== null) {
						const settlement = mountedBatchPageSettlement(mountedReadyStudentId, results);
						if (settlement !== null) {
							mountedResultSeen = true;
							mountedSettlement = settlement;
						}
					}
					for (const result of results) {
						if (!assessmentWasRecorded(result)) continue;
						const idx = entries.findIndex((entry) => entry.studentId === result.studentId);
						if (idx >= 0) {
							queueController?.updateEntry(result.studentId, {
								assessmentStatus: 'SENT',
								assessmentPoints: entries[idx].assessmentPoints
							});
						}
					}
				}
			);
			batchResults = outcome.summary;
			if (outcome.error === null && mountedReadyStudentId !== null && !mountedResultSeen) {
				mountedSettlement = 'delivery-uncertain';
			}
			if (outcome.error !== null) {
				batchError = true;
				return;
			}
		} catch {
			batchError = true;
			if (mountedReadyStudentId !== null) {
				mountedSettlement = 'delivery-uncertain';
			}
		} finally {
			if (mountedPrepared) workspace?.settlePublication(mountedSettlement);
			await refreshQueue();
			sending = false;
		}
	}
</script>

<svelte:head>
	<title>{title}</title>
</svelte:head>

<svelte:window onkeydown={onWindowKeydown} />

{#snippet initialStudentView(
	initialStudentRegion: StreamedRegion<InitialGradingStudent | null>,
	scope: ExerciseScope
)}
	{#if initialStudentRegion.ok}
		{#if mountDecision?.studentId === selectedEntry.studentId}
			{#if mountedRubric}
				<GradingWorkspace
					bind:this={workspace}
					courseId={course.id}
					{exerciseId}
					{lang}
					{rubricLang}
					rubricLanguages={availableRubricLanguages}
					rubric={mountedRubric}
					rubricRevision={mountedRubricRevision}
					{scope}
					weeks={data.weeks}
					entry={selectedEntry}
					initialStudent={mountDecision.student}
					{isTeacher}
					{initialStepRaw}
					layout={data.layout}
					bind:rubricOpen
					bind:libraryOpen
					{onEntryUpdate}
					entryIndex={selectedIdx}
				/>
			{:else}
				<div class="m-auto w-full max-w-2xl p-6">
					<EmptyState title={m.rubrics_exercise_no_rubric()} body={m.rubrics_no_rubric_body()} />
				</div>
			{/if}
		{:else if sentMountFailed}
			<div class="flex flex-1 flex-col items-center justify-center gap-2 text-sm">
				<p class="text-error-700 dark:text-error-400">{m.pages_load_error()}</p>
				<button
					type="button"
					onclick={retrySentMount}
					class="btn preset-outlined-surface-300-700 btn-sm"
				>
					{m.composer_retry()}
				</button>
			</div>
		{:else}
			<GradingWorkspaceSkeleton filenames={scope.submittableFileNames} />
		{/if}
	{:else}
		<RegionLoadError
			dependency={gradingWorkspaceLoadKey(course.id, exerciseId)}
			requestId={initialStudentRegion.requestId}
		/>
	{/if}
{/snippet}

{#if data.course && data.queue && data.scope && selectedEntry}
	{#key selectedEntry.studentId}
		{#if data.initialStudent.result}
			{@render initialStudentView(data.initialStudent.result, data.scope)}
		{:else}
			{#await data.initialStudent.promise}
				<GradingWorkspaceSkeleton filenames={data.scope.submittableFileNames} />
			{:then initialStudentRegion}
				{@render initialStudentView(initialStudentRegion, data.scope)}
			{/await}
		{/if}
	{/key}
	{#if switcherOpen}
		<GradingStudentSwitcher
			entries={queueController?.switcherEntries ?? entries}
			currentStudentId={selectedEntry?.studentId ?? null}
			query={queueController?.searchQuery ?? ''}
			total={queueController?.searchQuery.trim()
				? (queueController?.searchTotal ?? 0)
				: (queueController?.filteredTotal ?? entries.length)}
			summary={queueController?.summary ?? data.queue.summary}
			hasMore={(queueController?.searchNextCursor ?? null) !== null}
			searchFailed={queueController?.searchFailed ?? false}
			loading={switchingStudent ||
				(queueController?.searching ?? false) ||
				(queueController?.loadingPage ?? false)}
			exerciseName={data.queue.exerciseName}
			{isTeacher}
			{sending}
			{batchResults}
			{batchError}
			onSendReady={() => void sendReady()}
			onQueryChange={(value) => queueController?.setSearch(value)}
			onLoadMore={() => void queueController?.loadMoreSearch()}
			onRetrySearch={() => queueController?.retrySearch()}
			onSelect={selectStudent}
			onPrepare={warmStudentId}
			onclose={() => (switcherOpen = false)}
		/>
	{/if}
{:else if data.course && data.queue && data.scope === null}
	<div class="flex flex-1 flex-col items-center justify-center gap-1 px-6 text-center text-sm">
		<p class="font-medium text-error-700 dark:text-error-400">
			{m.grading_scope_missing()}
		</p>
		<p class="text-surface-600-400">{m.grading_scope_missing_hint()}</p>
	</div>
{:else if data.course && data.queue}
	<div class="flex flex-1 items-center justify-center text-sm text-surface-600">
		{m.grading_queue_pick_student()}
	</div>
{/if}
