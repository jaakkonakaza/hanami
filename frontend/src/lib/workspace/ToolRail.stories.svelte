<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import BracesIcon from '@lucide/svelte/icons/braces';
	import FileTextIcon from '@lucide/svelte/icons/file-text';
	import FolderTreeIcon from '@lucide/svelte/icons/folder-tree';
	import MessageSquareIcon from '@lucide/svelte/icons/message-square';
	import ToolRail from './ToolRail.svelte';
	import ToolRailButton from './ToolRailButton.svelte';

	const { Story } = defineMeta({
		title: 'Components/Tool rail',
		component: ToolRail,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<script lang="ts">
	let pane = $state<'files' | 'outline'>('files');
	let commentsOpen = $state(true);
	let sarifOpen = $state(false);
</script>

<Story name="Both edges" asChild>
	<div class="relative h-72 border border-surface-200-800">
		<div class="flex h-full items-center justify-center px-11 text-sm text-surface-600-400">
			Workspace content
		</div>
		<ToolRail side="left" label="Library pane view">
			<ToolRailButton
				icon={FolderTreeIcon}
				label="Files"
				pressed={pane === 'files'}
				onclick={() => (pane = 'files')}
			/>
			<ToolRailButton
				icon={FileTextIcon}
				label="Document"
				pressed={pane === 'outline'}
				onclick={() => (pane = 'outline')}
			/>
		</ToolRail>
		<ToolRail side="right" label="More actions">
			<ToolRailButton
				icon={MessageSquareIcon}
				label={commentsOpen ? 'Hide comment rail' : 'Show comment rail'}
				pressed={commentsOpen}
				onclick={() => (commentsOpen = !commentsOpen)}
			/>
			<ToolRailButton
				icon={BracesIcon}
				label="Edit SARIF"
				pressed={sarifOpen}
				onclick={() => (sarifOpen = !sarifOpen)}
			/>
		</ToolRail>
	</div>
</Story>
