<script lang="ts">
	import WorkspaceShell from './WorkspaceShell.svelte';
	import type { WorkspacePanelDefinition } from './workspace-shell';
	import { DividerJunction } from '$lib/components/divider-junction.svelte';
	import { untrack } from 'svelte';

	let {
		rail = false,
		mobile = false,
		width = 900,
		minPixels,
		maxPixels,
		animated = false,
		collapsible = false,
		leftCollapsible = false,
		junctionEnabled = false,
		onFilesPersist,
		onFilesCollapse,
		onCommentsPersist,
		onCommentsCollapse,
		onRowsPersist
	}: {
		rail?: boolean;
		mobile?: boolean;
		width?: number;
		minPixels?: number;
		maxPixels?: number;
		animated?: boolean;
		collapsible?: boolean;
		leftCollapsible?: boolean;
		junctionEnabled?: boolean;
		onFilesPersist?: (value: number) => void;
		onFilesCollapse?: () => void;
		onCommentsPersist?: (value: number) => void;
		onCommentsCollapse?: () => void;
		onRowsPersist?: () => void;
	} = $props();

	const junction = new DividerJunction();
	let rowPosition = $state(100);
	let animatedPanelVisible = $state(false);
	let railVisible = $state(untrack(() => rail));
	let filesVisible = $state(true);
	$effect(() => {
		if (!junctionEnabled) return;
		return junction.registerRows({
			setFromClientY: (clientY) => (rowPosition = clientY),
			persist: () => onRowsPersist?.(),
			reset: () => (rowPosition = 100),
			junctionY: () => 100
		});
	});
</script>

{#snippet files()}<div class="h-96">Files</div>{/snippet}
{#snippet content()}<div class="h-96">Content</div>{/snippet}
{#snippet comments()}<div class="h-96">Comments</div>{/snippet}
{#snippet mobileContent()}<div data-testid="mobile-workspace">Mobile</div>{/snippet}

{#if animated}
	<button type="button" onclick={() => (animatedPanelVisible = !animatedPanelVisible)}>
		Toggle comments
	</button>
{/if}

<div class="h-64" style:width="{width}px">
	<WorkspaceShell
		mobile={mobile ? mobileContent : undefined}
		junction={junctionEnabled ? junction : undefined}
		junctionPanelId={junctionEnabled ? 'test-files' : undefined}
		panels={[
			{
				id: 'test-files',
				label: 'Files',
				content: files,
				visible: filesVisible,
				overflow: 'auto',
				size: {
					initial: 20,
					default: 20,
					min: 10,
					max: 40,
					unit: 'percent',
					minPixels,
					maxPixels,
					collapse: leftCollapsible
						? {
								thresholdPixels: 72,
								onCollapse: () => {
									filesVisible = false;
									onFilesCollapse?.();
								}
							}
						: undefined,
					onPersist: onFilesPersist
				}
			},
			{ id: 'test-content', label: 'Content', content, overflow: 'auto' },
			{
				id: 'test-comments',
				label: 'Comments',
				content: comments,
				visible: animated ? animatedPanelVisible : railVisible,
				overflow: 'auto',
				transition: animated ? 'slide-horizontal' : undefined,
				size: {
					initial: 400,
					default: 400,
					min: 280,
					max: 640,
					unit: 'px',
					collapse: collapsible
						? {
								thresholdPixels: 72,
								onCollapse: () => {
									railVisible = false;
									onCommentsCollapse?.();
								}
							}
						: undefined,
					onPersist: onCommentsPersist
				}
			}
		] satisfies WorkspacePanelDefinition[]}
	/>
</div>

<output data-testid="junction-columns">{junction.columns ? 'registered' : 'missing'}</output>
<output data-testid="row-position">{rowPosition}</output>
