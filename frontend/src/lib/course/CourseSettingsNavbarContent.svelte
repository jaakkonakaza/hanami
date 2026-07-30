<script lang="ts">
	import CodeEditorToggleButton from '$lib/components/CodeEditorToggleButton.svelte';
	import SaveToolbar from '$lib/components/SaveToolbar.svelte';
	import type {
		CourseSettingsNavbarLiveController,
		WorkspaceNavbarViewModel
	} from '$lib/navbar/workspace-navbar';
	import { m } from '$lib/paraglide/messages';

	let {
		data,
		controller,
		part
	}: {
		data: Extract<WorkspaceNavbarViewModel, { kind: 'course-settings' }>;
		controller: CourseSettingsNavbarLiveController | null;
		part: 'actions' | 'mobile-title' | 'tools';
	} = $props();

	const view = $derived(controller ?? data);
	const saveState = $derived({
		status: view.save.status,
		saving: view.save.saving,
		dirty: view.save.dirty,
		save: () => controller?.saveSettings() ?? Promise.resolve(false),
		discard: () => controller?.discardSettings()
	});
</script>

{#if part === 'tools'}
	<div class="contents" data-page-navbar="course-settings-tools">
		{#if view.showControls}
			<SaveToolbar
				state={saveState}
				disabled={view.save.disabled}
				formValid={view.save.formValid}
			/>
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
		{/if}
	</div>
{/if}
