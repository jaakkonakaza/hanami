<script lang="ts">
	import ClipboardListIcon from '@lucide/svelte/icons/clipboard-list';
	import FolderTreeIcon from '@lucide/svelte/icons/folder-tree';
	import { onDestroy, onMount, tick, untrack } from 'svelte';
	import { beforeNavigate, replaceState } from '$app/navigation';
	import { page } from '$app/state';
	import ThreePanelWorkspace from '$lib/workspace/ThreePanelWorkspace.svelte';
	import ToolRailButton from '$lib/workspace/ToolRailButton.svelte';
	import AppDrawer from '$lib/components/AppDrawer.svelte';
	import { cookieStore } from '$lib/utils/cookie-store';
	import { ReviewState } from '$lib/review/review-state.svelte';
	import { revealAnnotationComment } from '$lib/review/deep-link';
	import { scrollToElement } from '$lib/utils/scroll';
	import { moduleNodeId } from '$lib/submissions/model/file-tree-ids';
	import { parseFileKey } from '$lib/submissions/model/file-ref';
	import type { Week } from '$lib/course/model/progress';
	import type { Rubric } from '$lib/grading/rubric-model';
	import { m } from '$lib/paraglide/messages';
	import type { RubricLanguage } from '$lib/grading/rubric';
	import GradingFileCard from './GradingFileCard.svelte';
	import GradingKeyboardHelp from './GradingKeyboardHelp.svelte';
	import GradingLibraryPane from './GradingLibraryPane.svelte';
	import { ApplyController, type ApplyResult } from './apply-controller.svelte';
	import {
		AssessmentState,
		type AssessmentStatus,
		type PublicationSettlement
	} from './assessment-state.svelte';
	import { buildSteps, clampStep, categoryDone } from './steps';
	import {
		loadGradingQueue,
		loadStudent,
		previewAssessment,
		sendAssessment
	} from '$lib/grading/grading.remote';
	import type { ExerciseScope, GradingQueueEntry } from '$lib/grading/queue';
	import type { InitialGradingStudent } from '$lib/grading/workspace';
	import type { DividerJunction } from '$lib/components/divider-junction.svelte';
	import { GRADING_FILE_FILTERS_DEFAULTS, GRADING_FILE_FILTERS_KEY } from './file-filters';
	import { persistedState } from '$lib/stores/persisted.svelte';
	import { handleAssessmentNavigation } from './assessment-navigation';
	import { handleShortcut, isEditableTarget, shortcuts } from '$lib/utils/keyboard-shortcuts';
	import { getSaveStatusState } from '$lib/stores/save-status.svelte';
	import RevisionConflictAlert from '$lib/components/RevisionConflictAlert.svelte';
	import { feedbackDisplayDocument } from '$lib/aplus/feedback-frame';
	import { getSubmissionFiles } from '$lib/review/review.remote';
	import { saveAssessment } from '$lib/grading/grading.remote';
	import GradingAssessmentPane from './GradingAssessmentPane.svelte';
	import GradingDocumentPane from './GradingDocumentPane.svelte';
	import GradingMobileBar from './GradingMobileBar.svelte';
	import RubricRevisionConflict from './RubricRevisionConflict.svelte';
	import { AssessmentPreviewState } from './assessment-preview-state.svelte';
	import { AssessmentPublicationState } from './assessment-publication-state.svelte';
	import { GradingStudentContent } from './grading-student-content.svelte';
	import { workspaceRubricForStudent } from './workspace-rubric';
	import { commentPlacement, EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
	import { getViewport } from '$lib/workspace/viewport.svelte';
	import { getUserPreferencesState } from '$lib/settings/user-preferences-state.svelte';
	import {
		AnnotationNavigationController,
		provideAnnotationNavigation
	} from '$lib/annotations/annotation-navigation.svelte';

	let {
		courseId,
		exerciseId,
		lang,
		rubricLang: initialFeedbackLanguage,
		rubricLanguages,
		rubric,
		rubricRevision = undefined,
		scope,
		weeks,
		entry,
		initialStudent,
		entryIndex,
		isTeacher,
		initialStepRaw,
		layout,
		rubricOpen = $bindable(true),
		libraryOpen = $bindable(true),
		onEntryUpdate
	}: {
		courseId: number;
		exerciseId: number;
		lang: string;
		rubricLang: RubricLanguage;
		rubricLanguages: RubricLanguage[];
		rubric: Rubric;
		rubricRevision?: number;
		scope: ExerciseScope;
		weeks: Week[];
		entry: GradingQueueEntry;
		initialStudent: InitialGradingStudent | null;
		entryIndex: number;
		isTeacher: boolean;
		initialStepRaw: string | null;
		layout: {
			columnLeftPercent: number;
			filesPercent: number;
			asideWidth: number;
		};
		rubricOpen?: boolean;
		libraryOpen?: boolean;
		onEntryUpdate: (idx: number, status: AssessmentStatus, points: number | null) => void;
	} = $props();
	const saveStatus = getSaveStatusState();
	const userPreferences = getUserPreferencesState();
	provideAnnotationNavigation(new AnnotationNavigationController());

	const studentQuery = () =>
		loadStudent({
			courseId,
			exerciseId,
			studentId: entry.studentId,
			submissionId: entry.submissionId,
			weekId: scope.weekId,
			module: scope.module,
			filename: scope.submittableFileNames[0] ?? 'submission'
		});

	const initialStudentData = untrack(() => initialStudent);
	const published =
		initialStudentData?.status === 'ready' && initialStudentData.data.assessment?.status === 'SENT';
	const workspaceRubricVersion = workspaceRubricForStudent(initialStudentData, {
		rubric: untrack(() => rubric),
		revision: untrack(() => rubricRevision) ?? null
	});
	if (workspaceRubricVersion === null) {
		throw new TypeError('Sent assessment has no rubric snapshot');
	}
	const workspaceRubric = workspaceRubricVersion.rubric;
	const workspaceRubricRevision = workspaceRubricVersion.revision ?? undefined;
	const review = new ReviewState({
		courseId: untrack(() => courseId),
		studentId: String(untrack(() => entry.studentId)),
		lang: untrack(() => lang),
		document: {
			studentId: String(untrack(() => entry.studentId)),
			title: '',
			blocks: [],
			fileAnnotations: {}
		},
		documentId: 'inMemory',
		initialFiles:
			initialStudentData?.status === 'ready' ? initialStudentData.initialFiles : undefined,
		openSource: 'keys',
		saveStatus,
		loadFiles: (input) => getSubmissionFiles(input),
		saveDocument: async () => ({ success: true, documentId: 'inMemory' })
	});
	review.setTree(
		untrack(() => weeks),
		false
	);
	review.expandedIds.add(String(untrack(() => scope.weekId)));
	review.expandedIds.add(untrack(() => moduleNodeId(scope.weekId, scope.module)));

	const fileFilters = persistedState(GRADING_FILE_FILTERS_KEY, GRADING_FILE_FILTERS_DEFAULTS);
	// Applied only after mount: the persisted filter lives in localStorage, which the server
	// cannot read, so the hydrating render must match the server-rendered card list first.
	onMount(() => {
		review.hideTemplateFiles = fileFilters.value.hideTemplateFiles;
	});
	$effect(() => {
		fileFilters.value.hideTemplateFiles = review.hideTemplateFiles;
	});
	onDestroy(() => fileFilters.dispose());

	const astate = new AssessmentState({
		courseId: untrack(() => courseId),
		exerciseId: untrack(() => exerciseId),
		studentId: untrack(() => entry.studentId),
		submissionId: untrack(() => entry.submissionId),
		memberIds: untrack(() => entry.members.map((member) => member.id)),
		initialFeedbackLanguage: untrack(() => initialFeedbackLanguage),
		feedbackLanguages: untrack(() => rubricLanguages),
		rubric: workspaceRubric,
		rubricRevision: workspaceRubricRevision,
		review,
		save: async (input) =>
			await saveAssessment(input).updates(
				loadGradingQueue({ courseId, exerciseId }),
				studentQuery()
			),
		onSaved: (status, points) =>
			onEntryUpdate(
				untrack(() => entryIndex),
				status,
				points
			)
	});
	const rubricLang = $derived(astate.feedbackLanguage);
	const studentContent = new GradingStudentContent({
		initial: initialStudentData,
		entry: untrack(() => entry),
		scope: untrack(() => scope),
		exerciseId: untrack(() => exerciseId),
		review,
		assessment: astate,
		load: studentQuery
	});
	const autoFeedbackDocument = $derived(
		studentContent.submission?.autoFeedback
			? feedbackDisplayDocument(studentContent.submission.autoFeedback)
			: null
	);
	$effect(() => {
		saveStatus.value = astate.saveState;
	});
	astate.attach();
	onDestroy(() => {
		astate.dispose();
		studentContent.dispose();
		review.dispose();
	});
	let conflictReloading = false;
	function reloadConflict() {
		conflictReloading = true;
		window.location.reload();
	}
	beforeNavigate((navigation) => {
		if (!conflictReloading) handleAssessmentNavigation(navigation, astate);
	});

	export function flush(): Promise<boolean> {
		return astate.flush();
	}

	export function preparePublication(): Promise<boolean> {
		return astate.preparePublication();
	}

	export function settlePublication(settlement: PublicationSettlement): void {
		astate.settlePublication(settlement);
	}

	const steps = buildSteps(workspaceRubric);
	let step = $state(
		clampStep(
			untrack(() => initialStepRaw),
			steps.length
		)
	);
	const activeStep = $derived(steps[step]);
	const activeCategory = $derived(activeStep.kind === 'category' ? activeStep.category : null);
	const done = $derived(
		steps.map((candidate) =>
			candidate.kind === 'category'
				? categoryDone(
						workspaceRubric,
						candidate.category,
						astate.selections[candidate.category.id],
						review.doc.fileAnnotations
					)
				: false
		)
	);

	function goToStep(next: number) {
		controller.cancelPending();
		step = Math.max(0, Math.min(steps.length - 1, next));
		const url = new URL(page.url);
		url.searchParams.set('step', String(step));
		url.searchParams.set('student', String(entry.studentId));
		replaceState(url, page.state);
	}

	onMount(() => {
		studentContent.prefetch();
		if (initialStudentData === null) {
			void studentContent.load();
		}
	});

	const fileCards = $state<Record<string, GradingFileCard | undefined>>({});
	const controller = new ApplyController({
		review,
		astate,
		cardApi: (key) => fileCards[key]
	});

	let justAppliedId = $state<string | null>(null);
	let justAppliedTimeout: ReturnType<typeof setTimeout> | undefined;
	let justAppliedFrame = 0;
	function cancelAppliedFrame() {
		if (justAppliedFrame !== 0 && typeof cancelAnimationFrame === 'function') {
			cancelAnimationFrame(justAppliedFrame);
		}
		justAppliedFrame = 0;
	}

	function flashApplied(id: string) {
		justAppliedId = null;
		clearTimeout(justAppliedTimeout);
		cancelAppliedFrame();
		justAppliedFrame = requestAnimationFrame(() => {
			justAppliedFrame = 0;
			justAppliedId = id;
			justAppliedTimeout = setTimeout(() => (justAppliedId = null), 1300);
		});
	}

	onDestroy(() => {
		cancelAppliedFrame();
		clearTimeout(justAppliedTimeout);
		controller.cancelPending();
	});

	async function jumpToAnnotation(fileKey: string, annotationId: string) {
		if (await revealAnnotationComment(annotationId)) return;
		await showFile(fileKey);
		fileCards[fileKey]?.focusAnnotation(annotationId);
	}

	function onApplied(result: ApplyResult) {
		if (result.applied) {
			flashApplied(result.id);
			return;
		}
		if ('pending' in result) return;
		if (result.existing.kind === 'annotation') {
			void jumpToAnnotation(result.existing.fileKey, result.existing.id);
		}
		flashApplied(result.existing.id);
	}

	function onWindowFocusIn(event: FocusEvent) {
		if (!controller.pending) return;
		const target = event.target instanceof Element ? event.target : null;
		if (!target?.closest('[data-annotation-id]')) return;
		const result = controller.applyPending();
		if (result) onApplied(result);
	}

	async function showFile(fileKey: string) {
		activeFileKey = fileKey;
		fileCards[fileKey]?.reveal();
		const cached = review.cache.get(fileKey);
		if (typeof cached !== 'object') await review.loadFile(parseFileKey(fileKey));
		await tick();
		scrollToElement(fileKey, { offset: 8 });
	}

	let activeFileKey = $state<string | undefined>(
		untrack(
			() =>
				review.visibleOpenFileViews.find((view) => view.state === 'ready')?.key ??
				review.visibleOpenFileViews[0]?.key
		)
	);

	const previewState = new AssessmentPreviewState();
	const loadedCodeFiles = $derived(
		[...review.cache]
			.filter(([, file]) => file !== 'loading' && file !== 'error' && file.kind === 'code')
			.map(([key]) => key)
			.sort()
			.join('\n')
	);
	$effect(() => {
		if (studentContent.loadState !== 'ready' || activeStep.kind !== 'finalize') return;
		void astate.contentRevision;
		void loadedCodeFiles;
		void rubricLang;
		const assessment = untrack(() => astate.input());
		const generation = previewState.begin();
		const timeout = setTimeout(
			() =>
				void previewState.load(generation, () =>
					previewAssessment({
						courseId,
						exerciseId,
						studentId: published ? entry.studentId : null,
						assessment
					})
				),
			150
		);
		return () => {
			clearTimeout(timeout);
			previewState.cancel(generation);
		};
	});

	const publication = new AssessmentPublicationState({
		prepare: () => astate.preparePublication(),
		publish: async () => {
			const assessmentRevision = astate.revision;
			if (assessmentRevision === null) throw new TypeError('Assessment has no revision');
			return await sendAssessment({
				courseId,
				exerciseId,
				studentId: entry.studentId,
				assessmentRevision
			}).updates(loadGradingQueue({ courseId, exerciseId }), studentQuery());
		},
		settle: (settlement) => astate.settlePublication(settlement)
	});

	let helpOpen = $state(false);

	function onWindowKeydown(event: KeyboardEvent) {
		if (event.defaultPrevented) return;
		if (
			handleShortcut(event, shortcuts.save, () => {
				if (studentContent.loadState !== 'ready') return;
				if (event.target instanceof HTMLInputElement && event.target.type === 'number') {
					event.target.blur();
					event.target.focus({ preventScroll: true });
				}
				void astate.save();
			})
		)
			return;
		if (studentContent.loadState !== 'ready' || helpOpen) return;
		const inEditable = isEditableTarget(event.target);

		if (event.key === 'Escape' && controller.pending) {
			event.preventDefault();
			controller.cancelPending();
			return;
		}

		if (inEditable || event.metaKey || event.ctrlKey || event.altKey) return;
		if (event.key === '[') {
			event.preventDefault();
			goToStep(step - 1);
		} else if (event.key === ']') {
			event.preventDefault();
			goToStep(step + 1);
		} else if (event.key === '?') {
			event.preventDefault();
			helpOpen = true;
		}
	}

	const viewport = getViewport();
	let sheetOpen = $state(false);
	let rubricSheetOpen = $state(false);
	const rubricPanelOpen = $derived(viewport.medium && rubricOpen);
	const commentsInRail = $derived(
		commentPlacement(userPreferences?.preferences ?? EMPTY_USER_PREFERENCES, rubricPanelOpen) ===
			'rail'
	);

	function setRubricOpen(open: boolean) {
		rubricOpen = open;
		cookieStore.set('grading-rubric-open', String(open));
	}

	// Also covers drag-collapse, which mutates the binding inside ThreePanelWorkspace.
	let persistedLibraryOpen = untrack(() => libraryOpen);
	$effect(() => {
		if (libraryOpen === persistedLibraryOpen) return;
		persistedLibraryOpen = libraryOpen;
		cookieStore.set('grading-library-open', String(libraryOpen));
	});
</script>

<svelte:window onkeydown={onWindowKeydown} onfocusin={onWindowFocusIn} />

{#snippet library(junction: DividerJunction)}
	<GradingLibraryPane
		{review}
		{junction}
		{controller}
		{activeCategory}
		rubricType={workspaceRubric.type}
		lang={rubricLang}
		languages={rubricLanguages}
		onLanguageChange={(language) => {
			controller.cancelPending();
			astate.feedbackLanguage = language;
		}}
		readonly={astate.readonly}
		initialFilesPercent={layout.filesPercent}
		onFileActivate={(fileKey) => void showFile(fileKey)}
		{activeFileKey}
		{onApplied}
	/>
{/snippet}

{#snippet asidePane()}
	<GradingAssessmentPane
		{activeStep}
		{step}
		stepCount={steps.length}
		{astate}
		{controller}
		rubric={workspaceRubric}
		lang={rubricLang}
		{isTeacher}
		{justAppliedId}
		preview={previewState.value}
		previewState={previewState.status}
		sending={publication.sending}
		sendError={publication.error === 'save'
			? m.pages_autosave_error()
			: publication.error === 'send'
				? m.grading_send_error()
				: null}
		sendWarning={publication.warning === 'reconciliation'
			? m.grading_send_reconciliation_warning()
			: publication.warning === 'delivery-uncertain'
				? m.grading_send_delivery_uncertain_warning()
				: null}
		saveBeforeSendFailed={publication.error === 'save'}
		onJumpToAnnotation={jumpToAnnotation}
		editCodeComments={commentsInRail}
		onGoToStep={goToStep}
		onSend={() => void publication.send()}
		onRetrySave={() => void publication.retrySave()}
	/>
{/snippet}

{#snippet libraryTools()}
	<ToolRailButton
		icon={FolderTreeIcon}
		label={m.pages_files_title()}
		pressed={libraryOpen}
		data-grading-library-toggle
		onclick={() => (libraryOpen = !libraryOpen)}
	/>
{/snippet}

{#snippet documentTools()}
	<ToolRailButton
		icon={ClipboardListIcon}
		label={rubricOpen ? m.grading_rubric_hide() : m.grading_rubric_show()}
		pressed={rubricOpen}
		data-grading-rubric-toggle
		onclick={() => setRubricOpen(!rubricOpen)}
	/>
{/snippet}

{#snippet documentPane()}
	<GradingDocumentPane
		{steps}
		{step}
		{done}
		lang={rubricLang}
		onStep={goToStep}
		{entry}
		loadState={studentContent.loadState}
		{scope}
		onRetryLoad={() => void studentContent.load()}
		{astate}
		submissionMeta={studentContent.submission}
		{autoFeedbackDocument}
		{review}
		rubric={workspaceRubric}
		{controller}
		{activeCategory}
		{fileCards}
		{activeFileKey}
		onFileFocus={(key) => (activeFileKey = key)}
		onSelectPhrase={() => (sheetOpen = true)}
		externalCategoryId={commentsInRail ? (activeCategory?.id ?? null) : null}
	/>
{/snippet}

{#snippet bar()}
	<GradingMobileBar onFiles={() => (sheetOpen = true)} onRubric={() => (rubricSheetOpen = true)} />
{/snippet}

{#if astate.publicationReviewRequired}
	<div class="absolute inset-x-4 top-4 z-50 mx-auto max-w-3xl">
		<RevisionConflictAlert
			title={m.grading_send_review_required_title()}
			body={m.grading_send_review_required()}
			onreload={reloadConflict}
		/>
	</div>
{:else if astate.saveState === 'conflict'}
	<div class="absolute inset-x-4 top-4 z-50 mx-auto max-w-3xl">
		{#if astate.rubricConflict}
			<RubricRevisionConflict
				conflict={astate.rubricConflict}
				lang={rubricLang}
				{isTeacher}
				onreload={reloadConflict}
				onrebase={() => void astate.acknowledgeRubricRevision()}
			/>
		{:else}
			<RevisionConflictAlert onreload={reloadConflict} />
		{/if}
	</div>
{/if}

<ThreePanelWorkspace
	persistenceKey="grading"
	{library}
	{libraryTools}
	{documentTools}
	document={documentPane}
	documentOverflow="hidden"
	aside={rubricPanelOpen ? asidePane : undefined}
	asideLabel={m.pages_rubric_button()}
	onAsideCollapse={() => setRubricOpen(false)}
	{bar}
	bind:sheetOpen
	bind:libraryOpen
	sheetTitle={m.pages_files_title()}
	initialLeftPercent={layout.columnLeftPercent}
	initialAsideWidth={layout.asideWidth}
/>

{#if !viewport.medium}
	<AppDrawer bind:open={rubricSheetOpen} title={m.pages_rubric_button()}>
		<div class="h-full overflow-y-auto pb-8">
			{@render asidePane()}
		</div>
	</AppDrawer>
{/if}

{#if helpOpen}
	<GradingKeyboardHelp onclose={() => (helpOpen = false)} />
{/if}
