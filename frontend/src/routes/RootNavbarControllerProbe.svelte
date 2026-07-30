<script lang="ts">
	import { onDestroy } from 'svelte';
	import type {
		GradingSubmissionsNavbarLiveController,
		ReviewNavbarLiveController,
		StaffFeedbackNavbarLiveController
	} from '$lib/navbar/workspace-navbar';
	import { optionalWorkspaceNavbarTarget } from '$lib/navbar/workspace-navbar-context.svelte';

	let {
		kind
	}: {
		kind: 'grading-submissions' | 'staff-feedback' | 'review';
	} = $props();

	const target = optionalWorkspaceNavbarTarget();
	let disconnect: (() => void) | null = null;
	let selectedStudentId = $state<number | null>(null);

	const submissionsController: GradingSubmissionsNavbarLiveController = {
		kind: 'grading-submissions',
		slug: 'test-course',
		exerciseId: 22,
		options: [
			{
				value: '22',
				label: 'A deliberately long streamed assignment title'
			}
		],
		readyCount: 3,
		autoAssignDisabled: false,
		sendDisabled: false,
		sendingAll: false,
		readOnly: false,
		autoAssign: () => undefined,
		sendReady: () => undefined
	};
	const staffFeedbackController: StaffFeedbackNavbarLiveController = {
		kind: 'staff-feedback',
		get selectedStudentId() {
			return selectedStudentId;
		},
		get selectedStudentName() {
			return selectedStudentId === null ? undefined : 'Streamed Student';
		},
		clearStudent: () => {
			selectedStudentId = null;
		}
	};
	const reviewController: ReviewNavbarLiveController = {
		kind: 'review',
		studentId: '81',
		studentName: 'Student 081',
		feedbacksBase: '/test-course/feedbacks',
		documents: [],
		currentDocument: {
			id: 'review-1',
			title: 'Fixture feedback',
			sharedWithStudent: true,
			updatedAtMillis: null
		},
		hasMoreDocuments: false,
		documentsLoading: false,
		documentsLoadError: false,
		canUndo: true,
		canRedo: false,
		switchStudent: () => undefined,
		email: () => undefined,
		changePublication: () => undefined,
		undo: () => undefined,
		redo: () => undefined,
		loadMoreDocuments: () => undefined
	};

	function connect(): void {
		disconnect?.();
		const controller =
			kind === 'grading-submissions'
				? submissionsController
				: kind === 'staff-feedback'
					? staffFeedbackController
					: reviewController;
		disconnect = target?.connect(controller) ?? null;
	}

	onDestroy(() => disconnect?.());
</script>

<button type="button" onclick={connect}>Connect navbar controller</button>
{#if kind === 'staff-feedback'}
	<button type="button" onclick={() => (selectedStudentId = 7)}>Select streamed student</button>
{/if}
