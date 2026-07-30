<script lang="ts">
	import CodeBlockSkeleton from '$lib/files/CodeBlockSkeleton.svelte';
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import ChevronDownIcon from '@lucide/svelte/icons/chevron-down';
	import { cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';
	import { Collapsible, useCollapsible } from '@skeletonlabs/skeleton-svelte';
	import type { Snippet } from 'svelte';
	import type { HTMLAttributes } from 'svelte/elements';

	let {
		id,
		filename,
		collapsed,
		onToggleCollapse,
		loading = false,
		deferred = false,
		highlighted = false,
		titleSkeleton = false,
		skeletonLines = 8,
		heading = 'h2',
		class: sectionClass,
		headerClass,
		headerAttrs,
		header = $bindable(null),
		beforeToggle,
		afterTitle,
		metadata,
		actions,
		body
	}: {
		id?: string;
		filename: string;
		collapsed: boolean;
		onToggleCollapse: () => void;
		loading?: boolean;
		deferred?: boolean;
		highlighted?: boolean;
		/** The filename is not known yet; renders a name bar with a screen-reader label instead. */
		titleSkeleton?: boolean;
		skeletonLines?: number;
		/** Heading level of the filename (document outline differs per page). */
		heading?: 'h2' | 'h3' | 'h4';
		class?: string;
		headerClass?: string;
		/** Toolbar semantics / keyboard wiring for the header element. */
		headerAttrs?: HTMLAttributes<HTMLDivElement>;
		/** The header element, for callers that manage focus within it. */
		header?: HTMLElement | null;
		beforeToggle?: Snippet;
		/** Between the filename and the spacer (assignment link). */
		afterTitle?: Snippet;
		metadata?: Snippet;
		/** Trailing header controls (badges, menus, close). */
		actions?: Snippet;
		body?: Snippet;
	} = $props();

	const uid = $props.id();
	const collapsible = useCollapsible(() => ({
		id: uid,
		open: !collapsed,
		onOpenChange: ({ open }) => {
			if (open === collapsed) onToggleCollapse();
		}
	}));

	function registerHeader(node: HTMLElement) {
		header = node;
		return () => {
			if (header === node) header = null;
		};
	}
</script>

{#snippet title()}
	{#if titleSkeleton}
		<span class="sr-only">{m.file_loading_name()}</span>
		<SkeletonBar as="span" class="block h-4 w-40 max-w-full animate-pulse rounded" />
	{:else}
		{filename}
	{/if}
{/snippet}

<Collapsible.Provider value={collapsible}>
	{#snippet element(rootAttrs)}
		<!-- Skeleton's [data-part=root] makes this a centered flex column with a
		     gap when open; items-stretch!/gap-0! restore the plain card stack. -->
		<section
			{...rootAttrs as HTMLAttributes<HTMLElement>}
			{id}
			aria-busy={loading}
			class={cn(
				'items-stretch! gap-0! overflow-visible rounded-lg bg-surface-50-950',
				sectionClass
			)}
		>
			<div
				{@attach registerHeader}
				{...headerAttrs}
				class={cn(
					'pointer-events-none sticky top-0 z-10 min-w-0 bg-surface-50-950',
					!collapsed && '-mt-3',
					headerClass
				)}
			>
				{#if !collapsed}<div
						data-file-card-header-spacer
						aria-hidden="true"
						class="pointer-events-none h-3 bg-surface-50-950"
					></div>{/if}
				<div
					data-file-card-header-body
					class={cn(
						'pointer-events-auto min-w-0 rounded-t-lg border-x border-t bg-primary-50 transition-colors dark:bg-primary-950',
						highlighted ? 'border-primary-400-600' : 'border-surface-300-700',
						collapsed && 'rounded-b-lg border-b'
					)}
				>
					{#if beforeToggle}
						<div
							data-file-header-grid
							class="grid min-w-0 grid-cols-[auto_minmax(0,1fr)_auto] items-center gap-x-1.5 gap-y-0.5 px-2 py-1.5"
						>
							<div
								data-file-header-row="primary"
								class="col-start-1 row-start-1 flex justify-center"
							>
								{@render beforeToggle()}
							</div>
							<div class="col-start-2 row-start-1 flex min-w-0 items-center gap-1.5">
								<svelte:element
									this={heading}
									class="min-w-0 truncate text-sm font-semibold text-surface-950-50"
								>
									{@render title()}
								</svelte:element>
								{@render afterTitle?.()}
							</div>
							<div class="col-start-3 row-start-1 flex min-w-0 items-center gap-1">
								{@render actions?.()}
							</div>
							<div
								data-file-header-row="secondary"
								class="col-start-1 row-start-2 flex justify-center"
							>
								<Collapsible.Trigger>
									{#snippet element(triggerAttrs)}
										<button
											{...triggerAttrs}
											type="button"
											aria-label={collapsed ? m.composer_expand_file() : m.composer_collapse_file()}
											title={collapsed ? m.composer_expand_file() : m.composer_collapse_file()}
											class="touch-target btn-icon shrink-0 btn-icon-sm hover:bg-primary-200 dark:hover:bg-primary-900"
										>
											<ChevronDownIcon
												class={cn('size-4 transition-transform', collapsed && '-rotate-90')}
												aria-hidden="true"
											/>
										</button>
									{/snippet}
								</Collapsible.Trigger>
							</div>
							{#if metadata}
								<div
									class="col-start-2 col-end-4 row-start-2 flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1"
								>
									{@render metadata()}
								</div>
							{/if}
						</div>
					{:else}
						<div class="flex min-w-0 items-center gap-1.5 px-2 py-1.5">
							<Collapsible.Trigger>
								{#snippet element(triggerAttrs)}
									<button
										{...triggerAttrs}
										type="button"
										aria-label={collapsed ? m.composer_expand_file() : m.composer_collapse_file()}
										title={collapsed ? m.composer_expand_file() : m.composer_collapse_file()}
										class="touch-target btn-icon shrink-0 btn-icon-sm hover:bg-primary-200 dark:hover:bg-primary-900"
									>
										<ChevronDownIcon
											class={cn('size-4 transition-transform', collapsed && '-rotate-90')}
											aria-hidden="true"
										/>
									</button>
								{/snippet}
							</Collapsible.Trigger>
							<svelte:element
								this={heading}
								class="min-w-0 truncate text-sm font-semibold text-surface-950-50"
							>
								{@render title()}
							</svelte:element>
							{@render afterTitle?.()}
							<div class="grow"></div>
							{@render actions?.()}
						</div>
					{/if}
				</div>
			</div>

			<Collapsible.Content
				data-file-card-content
				class={cn(
					!collapsed && [
						'overflow-clip rounded-b-lg border-x border-b transition-colors',
						highlighted ? 'border-primary-400-600' : 'border-surface-300-700'
					]
				)}
			>
				<!-- Check `collapsed` before the machine state so a collapsed card
				     never mounts its heavy, possibly fetching body. While collapsed,
				     consumers read `codeBlock == null` for focus routing. Unmounting the
				     body prevents the exit height animation; opening still animates. -->
				{#if !collapsed}
					{#if loading || deferred}
						<CodeBlockSkeleton lines={skeletonLines} />
					{:else}
						{@render body?.()}
					{/if}
				{/if}
			</Collapsible.Content>
		</section>
	{/snippet}
</Collapsible.Provider>
