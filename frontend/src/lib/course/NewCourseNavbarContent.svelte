<script lang="ts">
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import CodeEditorToggleButton from '$lib/components/CodeEditorToggleButton.svelte';
	import NavbarSeparator from '$lib/navbar/NavbarSeparator.svelte';
	import type {
		NewCourseNavbarLiveController,
		WorkspaceNavbarViewModel
	} from '$lib/navbar/workspace-navbar';
	import { m } from '$lib/paraglide/messages';
	import { navbarCrumbControl, navbarPrimaryButton } from '$lib/utils/tailwind';

	let {
		data,
		controller,
		part
	}: {
		data: Extract<WorkspaceNavbarViewModel, { kind: 'new-course' }>;
		controller: NewCourseNavbarLiveController | null;
		part: 'actions' | 'mobile-title' | 'tools';
	} = $props();

	const view = $derived(controller ?? data);
</script>

{#if part === 'actions' && view.selected}
	<div
		class="hidden min-w-0 items-center overflow-hidden lg:flex"
		data-page-navbar="new-course-actions"
	>
		<NavbarSeparator visibility="always" />
		<span class={navbarCrumbControl}>
			<span class="block max-w-64 truncate text-sm font-medium">{view.draftName}</span>
		</span>
	</div>
{:else if part === 'mobile-title' && view.selected}
	<span class="block max-w-40 truncate text-sm font-medium" data-page-navbar="new-course-title">
		{view.draftName}
	</span>
{:else if part === 'tools'}
	<div class="flex shrink-0 items-center gap-2" data-page-navbar="new-course-tools">
		{#if view.selected}
			<CodeEditorToggleButton
				open={view.codeEditorOpen}
				label={m.settings_code_editor()}
				closeLabel={m.dialog_close()}
				appearance="navbar"
				class="lg:hidden"
				onclick={(event) => {
					if (view.codeEditorOpen) controller?.closeCodeEditor();
					else controller?.openCodeEditor(event.currentTarget as HTMLButtonElement);
				}}
			/>
			<button
				type="button"
				class={navbarPrimaryButton}
				disabled={view.disabled || !view.formValid}
				onclick={() => void controller?.createCourse()}
			>
				{#if view.saving}<LoaderIcon class="size-4 animate-spin" aria-hidden="true" />{/if}
				{m.settings_new_course_create()}
			</button>
		{/if}
	</div>
{/if}
