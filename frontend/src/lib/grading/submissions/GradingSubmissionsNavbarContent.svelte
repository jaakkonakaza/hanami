<script lang="ts">
	import type {
		GradingSubmissionsNavbarLiveController,
		WorkspaceNavbarViewModel
	} from '$lib/navbar/workspace-navbar';
	import SubmissionQueueNavbarTools from './SubmissionQueueNavbarTools.svelte';
	import SubmissionExercisePicker from './SubmissionExercisePicker.svelte';

	let {
		data,
		controller,
		part
	}: {
		data: Extract<WorkspaceNavbarViewModel, { kind: 'grading-submissions' }>;
		controller: GradingSubmissionsNavbarLiveController | null;
		part: 'actions' | 'mobile-title' | 'tools';
	} = $props();

	const view = $derived(controller ?? data);
</script>

{#if part === 'tools'}
	<div class="contents" data-grading-submissions-navbar="tools">
		<SubmissionQueueNavbarTools
			readyCount={view.readyCount}
			autoAssignDisabled={view.autoAssignDisabled}
			sendDisabled={view.sendDisabled}
			sendingAll={view.sendingAll}
			onAutoAssign={controller ? () => controller.autoAssign() : undefined}
			onSendReady={controller ? () => controller.sendReady() : undefined}
			readOnly={view.readOnly}
		/>
	</div>
{:else if part === 'actions'}
	<div data-grading-submissions-navbar="actions">
		<SubmissionExercisePicker
			slug={view.slug}
			exerciseId={view.exerciseId}
			options={view.options}
		/>
	</div>
{/if}
