<script lang="ts">
	import { onDestroy, untrack } from 'svelte';
	import SaveStatusIndicator from '$lib/components/SaveStatusIndicator.svelte';
	import { SaveStatusState, setSaveStatusState } from '$lib/stores/save-status.svelte';
	import WorkspaceNavbarPresenter from './WorkspaceNavbarPresenter.svelte';
	import type {
		CourseSettingsNavbarLiveController,
		GradingSubmissionsNavbarLiveController,
		GradingWorkspaceNavbarLiveController,
		NewCourseNavbarLiveController,
		ReviewNavbarLiveController,
		RubricEditorNavbarLiveController,
		StaffFeedbackNavbarLiveController,
		WorkspaceNavbarLiveController,
		WorkspaceNavbarViewModel
	} from './workspace-navbar';
	import {
		provideWorkspaceNavbarTarget,
		type WorkspaceNavbarTarget
	} from './workspace-navbar-context.svelte';

	let {
		kind
	}: {
		kind: WorkspaceNavbarViewModel['kind'];
	} = $props();
	let activeKind = $state(untrack(() => kind));

	setSaveStatusState(new SaveStatusState());
	const target: WorkspaceNavbarTarget = provideWorkspaceNavbarTarget();
	let disconnect: (() => void) | null = null;
	let actionCount = $state(0);
	const save = {
		status: 'idle' as const,
		saving: false,
		dirty: true,
		formValid: true,
		disabled: false
	};
	const reviewController: ReviewNavbarLiveController = {
		kind: 'review',
		studentId: '42',
		studentName: 'Test Student',
		feedbacksBase: '/test-course/feedbacks',
		documents: [
			{
				id: 'review-1',
				studentId: 42,
				student: null,
				title: 'Week 1 feedback',
				commentCount: 2,
				sharedWithStudent: false,
				updatedAtMillis: Date.UTC(2026, 6, 15)
			}
		],
		currentDocument: {
			id: 'review-1',
			title: 'Week 1 feedback',
			sharedWithStudent: false,
			updatedAtMillis: Date.UTC(2026, 6, 15)
		},
		hasMoreDocuments: true,
		documentsLoading: false,
		documentsLoadError: false,
		canUndo: false,
		canRedo: false,
		switchStudent: () => (actionCount += 1),
		email: () => undefined,
		changePublication: () => undefined,
		undo: () => undefined,
		redo: () => undefined,
		loadMoreDocuments: () => undefined
	};
	const submissionsController: GradingSubmissionsNavbarLiveController = {
		kind: 'grading-submissions',
		slug: 'test-course',
		exerciseId: 22,
		options: [
			{ value: '18', label: 'Python data pipeline' },
			{ value: '22', label: 'Scala workflow' }
		],
		readyCount: 3,
		autoAssignDisabled: false,
		sendDisabled: false,
		sendingAll: false,
		readOnly: false,
		autoAssign: () => (actionCount += 1),
		sendReady: () => undefined
	};
	const rubricController: RubricEditorNavbarLiveController = {
		kind: 'rubric-editor',
		slug: 'test-course',
		exerciseId: 22,
		rubricTitle: 'Scala workflow rubric',
		exerciseIndex: 1,
		exerciseCount: 3,
		missingRubric: false,
		isTeacher: true,
		isNew: false,
		canChangeType: true,
		save,
		previousExercise: () => (actionCount += 1),
		nextExercise: () => (actionCount += 1),
		openExerciseSwitcher: () => (actionCount += 1),
		saveRubric: async () => {
			actionCount += 1;
			return true;
		},
		discardRubric: () => (actionCount += 1),
		openConfiguration: () => (actionCount += 1),
		openChangeType: () => (actionCount += 1),
		openDelete: () => (actionCount += 1)
	};
	const gradingController: GradingWorkspaceNavbarLiveController = {
		kind: 'grading-workspace',
		studentState: 'ready',
		studentLabel: 'Test Student',
		groupCount: 2,
		assessmentStatus: 'DRAFT',
		switchingStudent: false,
		canMovePrevious: true,
		canMoveNext: true,
		submissionArchiveUrl: '/test-course/grading/22/submissions/42/archive?student=7',
		submissionAplusUrl: 'https://plus.example.test/submissions/42',
		submissionFeedback: '<p>Automated A+ feedback</p>',
		toolsPending: false,
		previousStudent: () => (actionCount += 1),
		nextStudent: () => (actionCount += 1),
		warmPreviousStudent: () => undefined,
		warmNextStudent: () => undefined,
		openStudentSwitcher: () => (actionCount += 1)
	};
	const settingsController: CourseSettingsNavbarLiveController = {
		kind: 'course-settings',
		showControls: true,
		codeEditorOpen: false,
		save,
		saveSettings: async () => {
			actionCount += 1;
			return true;
		},
		discardSettings: () => (actionCount += 1),
		openCodeEditor: () => (actionCount += 1),
		closeCodeEditor: () => (actionCount += 1)
	};
	const newCourseController: NewCourseNavbarLiveController = {
		kind: 'new-course',
		selected: true,
		draftName: 'Programming 1',
		saving: false,
		formValid: true,
		disabled: false,
		codeEditorOpen: false,
		createCourse: async () => {
			actionCount += 1;
		},
		openCodeEditor: () => (actionCount += 1),
		closeCodeEditor: () => (actionCount += 1)
	};
	const feedbackController: StaffFeedbackNavbarLiveController = {
		kind: 'staff-feedback',
		selectedStudentId: 7,
		selectedStudentName: 'Test Student',
		clearStudent: () => (actionCount += 1)
	};
	const controller = $derived.by<WorkspaceNavbarLiveController | null>(() => {
		if (activeKind === 'review') return reviewController;
		if (activeKind === 'grading-submissions') return submissionsController;
		if (activeKind === 'rubric-editor') return rubricController;
		if (activeKind === 'grading-workspace') return gradingController;
		if (activeKind === 'course-settings') return settingsController;
		if (activeKind === 'new-course') return newCourseController;
		if (activeKind === 'staff-feedback') return feedbackController;
		return null;
	});
	const data: WorkspaceNavbarViewModel = $derived(controller ?? { kind: 'code-question' });

	function connect(): void {
		disconnect?.();
		const live = controller;
		if (live) disconnect = target.connect(live);
	}

	export function showSubmissionsNavbar(): void {
		activeKind = 'grading-submissions';
	}

	onDestroy(() => disconnect?.());
</script>

<button type="button" onclick={connect} disabled={!controller} data-navbar-controller-connect>
	Connect live controller
</button>
<output aria-label="Workspace navbar action count">{actionCount}</output>
<output aria-label="Workspace navbar kind">{activeKind}</output>
<nav class="flex h-14 items-center bg-primary-200 px-4">
	<WorkspaceNavbarPresenter {data} part="actions" />
	<div class="md:hidden">
		<WorkspaceNavbarPresenter {data} part="mobile-title" />
	</div>
	<span class="grow"></span>
	{#if data.kind === 'review' || data.kind === 'grading-workspace' || data.kind === 'code-question'}
		<SaveStatusIndicator />
	{/if}
	<WorkspaceNavbarPresenter {data} part="tools" />
</nav>
