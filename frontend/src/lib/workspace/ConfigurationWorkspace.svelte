<script lang="ts">
	import type { Snippet } from 'svelte';
	import WorkspaceShell from './WorkspaceShell.svelte';
	import ToolRail from './ToolRail.svelte';
	import type { WorkspacePanelDefinition } from './workspace-shell';

	let {
		form,
		editor,
		formLabel,
		editorLabel,
		editorVisible = true,
		editorMinPixels = 480,
		formId = 'configuration-form-panel',
		editorId = 'configuration-code-panel',
		tools,
		toolsLabel = editorLabel
	}: {
		form: Snippet;
		editor: Snippet;
		formLabel: string;
		editorLabel: string;
		editorVisible?: boolean;
		editorMinPixels?: number;
		formId?: string;
		editorId?: string;
		/** Right edge rail with panel toggles; shown from `lg`, where the split editor lives. */
		tools?: Snippet;
		toolsLabel?: string;
	} = $props();

	const panels = $derived([
		{
			id: formId,
			label: formLabel,
			content: form,
			overflow: 'auto'
		},
		{
			id: editorId,
			label: editorLabel,
			content: editor,
			visible: editorVisible,
			overflow: 'hidden',
			size: {
				initial: 42,
				default: 42,
				min: 30,
				max: 65,
				unit: 'percent',
				minPixels: editorMinPixels
			},
			transition: 'slide-horizontal'
		}
	] satisfies WorkspacePanelDefinition[]);
</script>

{#if tools}
	<div class="relative flex h-full min-h-0 flex-col">
		<div class="flex min-h-0 flex-1 lg:pr-11">
			<WorkspaceShell class="min-w-0" {panels} />
		</div>
		<ToolRail side="right" from="lg" label={toolsLabel} data-configuration-tool-rail>
			{@render tools()}
		</ToolRail>
	</div>
{:else}
	<WorkspaceShell class="h-0" {panels} />
{/if}
