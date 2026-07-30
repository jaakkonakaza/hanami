<script lang="ts">
	import type { WorkspaceNavbarViewModel } from './workspace-navbar';
	import {
		loadWorkspaceNavbarPresenter,
		type WorkspaceNavbarPresenter
	} from './workspace-navbar-presenter';
	import { optionalWorkspaceNavbarTarget } from './workspace-navbar-context.svelte';

	let {
		data,
		part
	}: {
		data: WorkspaceNavbarViewModel;
		part: 'actions' | 'mobile-title' | 'tools';
	} = $props();

	const target = optionalWorkspaceNavbarTarget();
	const controller = $derived(target?.controller ?? null);
	const reviewController = $derived(controller?.kind === 'review' ? controller : null);
	const submissionsController = $derived(
		controller?.kind === 'grading-submissions' ? controller : null
	);
	const rubricController = $derived(controller?.kind === 'rubric-editor' ? controller : null);
	const gradingController = $derived(controller?.kind === 'grading-workspace' ? controller : null);
	const settingsController = $derived(controller?.kind === 'course-settings' ? controller : null);
	const newCourseController = $derived(controller?.kind === 'new-course' ? controller : null);
	const feedbackController = $derived(controller?.kind === 'staff-feedback' ? controller : null);
	const presenterPromise = $derived(loadWorkspaceNavbarPresenter(data.kind));
</script>

{#snippet content(presenter: WorkspaceNavbarPresenter)}
	{#if data.kind === 'review' && presenter.kind === 'review'}
		<presenter.Component {data} controller={reviewController} {part} />
	{:else if data.kind === 'grading-submissions' && presenter.kind === 'grading-submissions'}
		<presenter.Component {data} controller={submissionsController} {part} />
	{:else if data.kind === 'rubric-editor' && presenter.kind === 'rubric-editor'}
		<presenter.Component {data} controller={rubricController} {part} />
	{:else if data.kind === 'grading-workspace' && presenter.kind === 'grading-workspace'}
		<presenter.Component {data} controller={gradingController} {part} />
	{:else if data.kind === 'course-settings' && presenter.kind === 'course-settings'}
		<presenter.Component {data} controller={settingsController} {part} />
	{:else if data.kind === 'new-course' && presenter.kind === 'new-course'}
		<presenter.Component {data} controller={newCourseController} {part} />
	{:else if data.kind === 'staff-feedback' && presenter.kind === 'staff-feedback'}
		<presenter.Component {data} controller={feedbackController} {part} />
	{/if}
{/snippet}

{@render content(await presenterPromise)}
