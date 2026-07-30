<script lang="ts">
	import WorkspaceShell from '$lib/workspace/WorkspaceShell.svelte';
	import type { WorkspacePanelDefinition } from '$lib/workspace/workspace-shell';
	import { cookieStore } from '$lib/utils/cookie-store';
	import { m } from '$lib/paraglide/messages';
	import AppDrawer from '$lib/components/AppDrawer.svelte';
	import { type Snippet } from 'svelte';
	import { DividerJunction } from '$lib/components/divider-junction.svelte';
	import { cn } from '$lib/utils/tailwind';
	import ToolRail from './ToolRail.svelte';

	let {
		library,
		libraryTools,
		document,
		documentTools,
		documentOverflow = 'auto',
		aside,
		asideLabel = m.students_table_comments(),
		asideOverflow = 'auto',
		bar,
		sheetOpen = $bindable(false),
		libraryOpen = $bindable(true),
		sheetTitle,
		initialLeftPercent,
		initialAsideWidth = 400,
		onAsideCollapse,
		persistenceKey = 'review'
	}: {
		library: Snippet<[DividerJunction]>;
		libraryTools?: Snippet;
		document: Snippet;
		documentTools?: Snippet;
		/** 'hidden' when the document pane mounts its own scroll region below a fixed header row. */
		documentOverflow?: 'auto' | 'hidden';
		aside?: Snippet;
		asideLabel?: string;
		asideOverflow?: 'auto' | 'hidden';
		bar?: Snippet;
		sheetOpen?: boolean;
		libraryOpen?: boolean;
		sheetTitle: string;
		initialLeftPercent: number;
		initialAsideWidth?: number;
		onAsideCollapse?: () => void;
		persistenceKey?: string;
	} = $props();

	const dividerJunction = new DividerJunction();
</script>

{#snippet libraryPanel()}
	<div class="flex h-full min-h-0 flex-col">
		{@render library(dividerJunction)}
	</div>
{/snippet}

{#snippet documentPanel()}
	<div class="flex h-full min-h-0">
		<div class="min-w-0 flex-1">{@render document()}</div>
	</div>
{/snippet}

{#snippet asidePanel()}
	<div class="h-full min-h-0">
		{@render aside?.()}
	</div>
{/snippet}

{#snippet mobileWorkspace()}
	{@render bar?.()}
	<AppDrawer bind:open={sheetOpen} title={sheetTitle}>
		{#if sheetOpen}
			{@render library(dividerJunction)}
		{/if}
	</AppDrawer>
{/snippet}

<div class="relative flex h-full min-h-0 flex-col">
	<div class={cn('flex min-h-0 flex-1', libraryTools && 'md:pl-11', documentTools && 'md:pr-11')}>
		<WorkspaceShell
			class="min-w-0"
			mobile={mobileWorkspace}
			junction={dividerJunction}
			junctionPanelId="left-pane"
			panels={[
				{
					id: 'left-pane',
					label: sheetTitle,
					content: libraryPanel,
					visible: libraryOpen,
					overflow: 'hidden',
					transition: 'slide-horizontal-left',
					size: {
						initial: initialLeftPercent,
						default: 20,
						min: 10,
						max: 50,
						unit: 'percent',
						minPixels: 220,
						maxPixels: 640,
						collapse: libraryTools
							? {
									thresholdPixels: 72,
									onCollapse: () => (libraryOpen = false)
								}
							: undefined,
						onPersist: (value) =>
							cookieStore.set(`${persistenceKey}-files-percent`, value.toString())
					}
				},
				{
					id: 'right-pane',
					label: sheetTitle,
					content: documentPanel,
					overflow: documentOverflow
				},
				{
					id: 'aside-pane',
					label: asideLabel,
					content: asidePanel,
					visible: aside !== undefined,
					overflow: asideOverflow,
					transition: 'slide-horizontal-right',
					size: {
						initial: initialAsideWidth,
						default: 400,
						min: 220,
						max: 640,
						unit: 'px',
						collapse: onAsideCollapse
							? {
									thresholdPixels: 72,
									onCollapse: onAsideCollapse
								}
							: undefined,
						onPersist: (value) =>
							cookieStore.set(`${persistenceKey}-comments-width`, value.toString())
					}
				}
			] satisfies WorkspacePanelDefinition[]}
		/>
	</div>
	{#if libraryTools}
		<ToolRail side="left" label={m.composer_pane_toggle()} data-library-tool-rail>
			{@render libraryTools()}
		</ToolRail>
	{/if}
	{#if documentTools}
		<ToolRail
			side="right"
			label={m.pages_more_actions()}
			data-document-tool-rail
			data-pane={aside === undefined ? 'document' : 'aside'}
		>
			{@render documentTools()}
		</ToolRail>
	{/if}
</div>
