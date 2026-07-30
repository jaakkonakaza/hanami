<script lang="ts">
	import ClipboardListIcon from '@lucide/svelte/icons/clipboard-list';
	import FolderTreeIcon from '@lucide/svelte/icons/folder-tree';
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import { m } from '$lib/paraglide/messages';
	import GradingWorkspaceSkeleton from './GradingWorkspaceSkeleton.svelte';
	import ThreePanelWorkspace from '$lib/workspace/ThreePanelWorkspace.svelte';
	import ToolRailButton from '$lib/workspace/ToolRailButton.svelte';

	let {
		layout = { columnLeftPercent: 20, asideWidth: 400, rubricOpen: true }
	}: {
		layout?: { columnLeftPercent: number; asideWidth: number; rubricOpen?: boolean };
	} = $props();
</script>

<div
	class="flex min-h-[38rem] flex-col"
	aria-busy="true"
	aria-label={m.grading_loading()}
	role="status"
>
	<ThreePanelWorkspace
		persistenceKey="grading"
		initialLeftPercent={layout.columnLeftPercent}
		initialAsideWidth={layout.asideWidth}
		sheetTitle={m.pages_files_title()}
		{library}
		{libraryTools}
		{documentTools}
		document={documentPane}
		aside={(layout.rubricOpen ?? true) ? asidePane : undefined}
		asideLabel={m.pages_rubric_button()}
	/>
</div>

{#snippet libraryTools()}
	<ToolRailButton icon={FolderTreeIcon} label={m.pages_files_title()} pressed disabled />
{/snippet}

{#snippet documentTools()}
	<ToolRailButton
		icon={ClipboardListIcon}
		label={(layout.rubricOpen ?? true) ? m.grading_rubric_hide() : m.grading_rubric_show()}
		pressed={layout.rubricOpen ?? true}
		disabled
	/>
{/snippet}

{#snippet library()}
	<div class="h-full space-y-3 border-r border-surface-200-800 p-3">
		<SkeletonBar class="h-9 w-full animate-pulse rounded-lg" />
		{#each Array(8) as _, index (index)}
			<div class="space-y-1.5 rounded-lg p-2" aria-hidden="true">
				<SkeletonBar
					class="h-3.5 animate-pulse rounded"
					style={`width: ${62 + (index % 3) * 9}%`}
				/>
				<SkeletonBar class="h-2.5 w-20 animate-pulse rounded" />
			</div>
		{/each}
	</div>
{/snippet}

{#snippet documentPane()}
	<div class="min-w-0 p-4">
		<GradingWorkspaceSkeleton filenames={[]} />
	</div>
{/snippet}

{#snippet asidePane()}
	<div class="min-h-full space-y-5 border-l border-surface-200-800 p-4">
		<SkeletonBar class="h-6 w-36 animate-pulse rounded" />
		{#each Array(3) as _, index (index)}
			<div class="space-y-3 rounded-xl border border-surface-200-800 p-4" aria-hidden="true">
				<SkeletonBar class="h-4 w-3/4 animate-pulse rounded" />
				<SkeletonBar class="h-16 w-full animate-pulse rounded-lg" />
			</div>
		{/each}
	</div>
{/snippet}
