<script lang="ts">
	import ConfigurationWorkspace from './ConfigurationWorkspace.svelte';

	let expanded = $state(false);
</script>

{#snippet settings()}
	<div class="p-4">
		<button type="button" onclick={() => (expanded = !expanded)}>Toggle extra settings</button>
		<div style:height={expanded ? '56rem' : '12rem'} data-testid="settings-content">
			Settings form
		</div>
	</div>
{/snippet}

{#snippet editor()}
	<div class="flex h-full min-h-0 flex-col">
		<div class="min-h-14 border-b border-surface-200-800">Editor tabs</div>
		<div class="min-h-0 flex-1">Editor</div>
		<div class="min-h-12 border-t border-surface-200-800" data-testid="editor-footer">
			Editor footer
		</div>
	</div>
{/snippet}

<div
	class="flex h-[36rem] min-h-0 flex-col overflow-y-auto"
	data-scroll-region
	data-testid="route-scroll-region"
>
	<ConfigurationWorkspace
		form={settings}
		{editor}
		formLabel="Settings form"
		editorLabel="Settings editor"
		editorMinPixels={360}
		formId="test-settings-form"
		editorId="test-settings-editor"
	/>
</div>
