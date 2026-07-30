<script lang="ts">
	import FileBlockCard from './FileBlockCard.svelte';
	import CommentBlockCard from './CommentBlockCard.svelte';
	import InsertDivider from './InsertDivider.svelte';
	import type { ReviewState, FileBlockView } from '$lib/review/review-state.svelte';
	import { scrollToElement } from '$lib/utils/scroll';
	import { getScrollRegion } from '$lib/workspace/scroll-region.svelte';
	import { createBlockReorder } from './block-reorder.svelte';
	import type { SvelteSet } from 'svelte/reactivity';
	import { onDestroy, tick, untrack } from 'svelte';
	import { cn } from '$lib/utils/tailwind';

	let {
		review,
		collapsedIds,
		highlightKey,
		focusCommentId,
		onAddComment,
		onRemoveFile,
		onRevealFile,
		onAddVersion,
		commentsExternal,
		highlightedAnnotationId,
		onAnnotationActivate
	}: {
		review: ReviewState;
		collapsedIds: SvelteSet<string>;
		highlightKey: string | null;
		focusCommentId: string | null;
		onAddComment: (index: number) => void;
		onRemoveFile: (view: FileBlockView) => void;
		onRevealFile: (blockId: string) => void;
		onAddVersion: (view: FileBlockView, exerciseId: number, submissionId: number) => void;
		commentsExternal?: boolean;
		highlightedAnnotationId?: string | null;
		onAnnotationActivate?: (id: string) => void;
	} = $props();
	const scrollRegion = getScrollRegion();

	const fileViews = $derived(new Map(review.fileBlockViews.map((view) => [view.block.id, view])));

	let listEl = $state<HTMLElement | null>(null);
	let settleTimeout: ReturnType<typeof setTimeout> | undefined;
	onDestroy(() => clearTimeout(settleTimeout));

	const reorder = untrack(() =>
		createBlockReorder(review, {
			dragType: 'composer-block',
			rows: () => Array.from(listEl?.querySelectorAll<HTMLElement>('[data-block-id]') ?? []),
			dropTarget: () => scrollRegion?.node ?? null,
			scroll: { element: () => scrollRegion?.node ?? null },
			edgePx: 80,
			maxStepPx: 24,
			onDropped: (blockId) => void ensureBlockVisible(blockId)
		})
	);
	/** Dragging collapses the rendered cards without changing their saved state. */
	const dragging = $derived(reorder.dragging);

	function listAttachment(node: HTMLElement) {
		listEl = node;
		return () => {
			if (listEl === node) listEl = null;
		};
	}

	function blockDraggable(blockId: string) {
		return (node: HTMLElement) => {
			const handle = node.querySelector<HTMLElement>('[data-drag-handle]');
			if (!handle) return;
			return reorder.makeDraggable(handle, blockId);
		};
	}

	$effect(() => reorder.monitor());

	function scrollBlockIntoView(el: HTMLElement) {
		scrollToElement(el, { offset: 6, onlyIfOffscreen: true });
	}

	/** Corrects the scroll position after editor overlays finish measuring. */
	async function ensureBlockVisible(blockId: string) {
		await tick();
		const el = listEl?.querySelector<HTMLElement>(`[data-block-id="${CSS.escape(blockId)}"]`);
		if (!el) return;
		scrollBlockIntoView(el);
		clearTimeout(settleTimeout);
		settleTimeout = setTimeout(() => scrollBlockIntoView(el), 250);
	}

	function moveUp(blockId: string) {
		const index = review.blocks.findIndex((block) => block.id === blockId);
		if (index > 0) {
			review.moveBlock(blockId, index - 1);
			void ensureBlockVisible(blockId);
		}
	}

	function moveDown(blockId: string) {
		const index = review.blocks.findIndex((block) => block.id === blockId);
		if (index !== -1 && index < review.blocks.length - 1) {
			review.moveBlock(blockId, index + 1);
			void ensureBlockVisible(blockId);
		}
	}

	function toggleCollapsed(blockId: string) {
		if (collapsedIds.has(blockId)) collapsedIds.delete(blockId);
		else collapsedIds.add(blockId);
	}

	const fileCards = $state<
		Record<
			string,
			{ focusCode: (edge: 'first' | 'last') => void; focusHeader: () => void } | undefined
		>
	>({});
	const commentCards = $state<
		Record<string, { focusEditor: (edge: 'start' | 'end') => void } | undefined>
	>({});

	function focusPreviousBlock(blockId: string) {
		const index = review.blocks.findIndex((block) => block.id === blockId);
		if (index <= 0) return;
		const previous = review.blocks[index - 1];
		if (previous.type === 'file') fileCards[previous.id]?.focusCode('last');
		else commentCards[previous.id]?.focusEditor('end');
	}

	function focusNextBlock(blockId: string) {
		const index = review.blocks.findIndex((block) => block.id === blockId);
		if (index === -1 || index >= review.blocks.length - 1) return;
		const next = review.blocks[index + 1];
		if (next.type === 'file') fileCards[next.id]?.focusHeader();
		else commentCards[next.id]?.focusEditor('start');
	}
</script>

{#snippet dropIndicator()}
	<div class="h-1 rounded-full bg-primary-500" aria-hidden="true"></div>
{/snippet}

<div {@attach listAttachment}>
	{#if !dragging}
		<InsertDivider onInsert={() => onAddComment(0)} />
	{/if}
	{#each review.blocks as block, index (block.id)}
		{#if dragging && reorder.dropIndex === index}
			{@render dropIndicator()}
		{/if}
		<div
			data-block-id={block.id}
			class={cn(dragging && 'my-2', reorder.dragId === block.id && 'opacity-40')}
			{@attach blockDraggable(block.id)}
		>
			<span data-review-scroll-anchor class="block h-0" aria-hidden="true"></span>
			{#if block.type === 'file'}
				{@const view = fileViews.get(block.id)}
				{#if view}
					<FileBlockCard
						bind:this={fileCards[block.id]}
						{review}
						{view}
						collapsed={dragging || collapsedIds.has(block.id)}
						highlight={highlightKey === view.key}
						canMoveUp={index > 0}
						canMoveDown={index < review.blocks.length - 1}
						onToggleCollapse={() => toggleCollapsed(block.id)}
						onMoveUp={() => moveUp(block.id)}
						onMoveDown={() => moveDown(block.id)}
						onRemove={() => onRemoveFile(view)}
						onRevealInTree={() => onRevealFile(block.id)}
						onAddVersion={(exerciseId, submissionId) =>
							onAddVersion(view, exerciseId, submissionId)}
						onNavigateUp={() => focusPreviousBlock(block.id)}
						onNavigateDown={() => focusNextBlock(block.id)}
						{commentsExternal}
						{highlightedAnnotationId}
						{onAnnotationActivate}
					/>
				{/if}
			{:else}
				<CommentBlockCard
					bind:this={commentCards[block.id]}
					{review}
					{block}
					focusOnMount={focusCommentId === block.id}
					canMoveUp={index > 0}
					canMoveDown={index < review.blocks.length - 1}
					onMoveUp={() => moveUp(block.id)}
					onMoveDown={() => moveDown(block.id)}
					onNavigateUp={() => focusPreviousBlock(block.id)}
					onNavigateDown={() => focusNextBlock(block.id)}
				/>
			{/if}
		</div>
		{#if !dragging}
			<InsertDivider onInsert={() => onAddComment(index + 1)} />
		{/if}
	{/each}
	{#if dragging && reorder.dropIndex === review.blocks.length}
		{@render dropIndicator()}
	{/if}
</div>
