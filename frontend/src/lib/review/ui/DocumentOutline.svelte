<script lang="ts">
	import EyeOffIcon from '@lucide/svelte/icons/eye-off';
	import FileIcon from '@lucide/svelte/icons/file';
	import FileTextIcon from '@lucide/svelte/icons/file-text';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import MessageSquareTextIcon from '@lucide/svelte/icons/message-square-text';
	import { tick, untrack } from 'svelte';
	import CommentBadge from '$lib/annotations/CommentBadge.svelte';
	import {
		annotationId,
		compareAnnotationPosition,
		contentHtml,
		isEmptyAnnotation,
		isStaffOnly,
		startLine,
		tone
	} from '$lib/annotations/annotations';
	import { htmlToPlainText } from '$lib/annotations/sarif';
	import { toneStyles, toneSymbols } from '$lib/annotations/tone';
	import PointBadge from '$lib/aplus/PointBadge.svelte';
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import { createBlockReorder } from './block-reorder.svelte';
	import { cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';

	let {
		review,
		activeBlockId,
		onActivateTitle,
		onActivateBlock,
		onActivateAnnotation
	}: {
		review: ReviewState;
		activeBlockId: string | null;
		onActivateTitle: () => void;
		onActivateBlock: (blockId: string) => void;
		onActivateAnnotation: (blockId: string, annotationId: string) => void;
	} = $props();

	const fileViews = $derived(new Map(review.fileBlockViews.map((view) => [view.block.id, view])));

	let containerEl = $state<HTMLElement | null>(null);
	let rovingId = $state<string | null>(null);
	const tabStopId = $derived(rovingId ?? activeBlockId ?? review.blocks[0]?.id ?? null);

	const reorder = untrack(() =>
		createBlockReorder(review, {
			dragType: 'composer-outline-row',
			rows: () =>
				Array.from(containerEl?.querySelectorAll<HTMLElement>('[data-outline-row]') ?? []),
			dropTarget: () => containerEl,
			scroll: { element: () => containerEl },
			edgePx: 48,
			maxStepPx: 16
		})
	);
	const dragging = $derived(reorder.dragging);

	function rowDraggable(node: HTMLElement, blockId: string) {
		return { destroy: reorder.makeDraggable(node, blockId) };
	}

	$effect(() => reorder.monitor());

	function focusRow(blockId: string) {
		rovingId = blockId;
		containerEl
			?.querySelector<HTMLElement>(`[data-outline-button="${CSS.escape(blockId)}"]`)
			?.focus();
	}

	function onRowKeydown(event: KeyboardEvent, blockId: string) {
		const index = review.blocks.findIndex((block) => block.id === blockId);
		if (index === -1) return;

		if (event.altKey && (event.key === 'ArrowUp' || event.key === 'ArrowDown')) {
			event.preventDefault();
			const to = event.key === 'ArrowUp' ? index - 1 : index + 1;
			if (to < 0 || to > review.blocks.length - 1) return;
			review.moveBlock(blockId, to);
			void tick().then(() => focusRow(blockId));
			return;
		}

		if (event.altKey) return;
		let to: number;
		switch (event.key) {
			case 'ArrowUp':
				to = index - 1;
				break;
			case 'ArrowDown':
				to = index + 1;
				break;
			case 'Home':
				to = 0;
				break;
			case 'End':
				to = review.blocks.length - 1;
				break;
			default:
				return;
		}
		event.preventDefault();
		if (to < 0 || to > review.blocks.length - 1) return;
		focusRow(review.blocks[to].id);
	}

	$effect(() => {
		const id = activeBlockId;
		const scroller = containerEl;
		if (id === null || !scroller || dragging) return;
		const row = scroller.querySelector<HTMLElement>(`[data-outline-row="${CSS.escape(id)}"]`);
		if (!row) return;
		const rect = row.getBoundingClientRect();
		const paneRect = scroller.getBoundingClientRect();
		if (rect.top < paneRect.top) scroller.scrollTop += rect.top - paneRect.top;
		else if (rect.bottom > paneRect.bottom) scroller.scrollTop += rect.bottom - paneRect.bottom;
	});
</script>

<div bind:this={containerEl} class="min-h-0 grow overflow-y-auto p-2">
	<button
		type="button"
		onclick={onActivateTitle}
		aria-label={m.document_edit_title()}
		class="mb-1 flex w-full min-w-0 items-center gap-2 rounded-lg px-2.5 py-2 text-left text-sm font-medium text-surface-700-300 outline-none hover:bg-surface-100 hover:text-surface-950-50 focus-visible:ring-2 focus-visible:ring-focus-ring dark:hover:bg-surface-800"
	>
		<FileTextIcon size={14} class="shrink-0" aria-hidden="true" />
		<span class="truncate">{review.title.trim() || m.students_untitled()}</span>
	</button>
	{#if review.blocks.length === 0}
		<div class="flex flex-col items-center gap-1 p-4 text-center text-sm text-surface-800-200">
			<p class="font-medium">{m.composer_empty_title()}</p>
			<p>{m.composer_outline_empty_hint()}</p>
		</div>
	{:else}
		<ul class="flex list-none flex-col gap-1">
			{#each review.blocks as block, index (block.id)}
				{#if dragging && reorder.dropIndex === index}
					<li aria-hidden="true"><div class="h-1 rounded-full bg-primary-500"></div></li>
				{/if}
				{@const active = activeBlockId === block.id}
				<li
					data-outline-row={block.id}
					use:rowDraggable={block.id}
					class={cn('overflow-hidden rounded-lg', reorder.dragId === block.id && 'opacity-40')}
				>
					<button
						type="button"
						data-outline-button={block.id}
						data-outline-id={block.id}
						aria-current={active ? 'true' : undefined}
						tabindex={block.id === tabStopId ? 0 : -1}
						title={m.composer_outline_reorder_hint()}
						onclick={() => onActivateBlock(block.id)}
						onfocus={() => (rovingId = block.id)}
						onkeydown={(event) => onRowKeydown(event, block.id)}
						class={cn(
							'flex w-full min-w-0 cursor-grab items-center gap-2 rounded-lg px-2.5 py-2 text-left text-sm outline-none focus-visible:ring-2 focus-visible:ring-focus-ring active:cursor-grabbing',
							active
								? 'bg-primary-100 font-medium text-primary-950 dark:bg-primary-950 dark:text-primary-100'
								: 'text-surface-700-300 hover:bg-surface-100 hover:text-surface-950-50 dark:hover:bg-surface-800'
						)}
					>
						{#if block.type === 'file'}
							{@const view = fileViews.get(block.id)}
							{@const commentCount = view ? review.annotationCount(view.key) : 0}
							{#if view?.state === 'loading'}
								<span class="animate-spin">
									<LoaderIcon size={14} class="shrink-0" aria-hidden="true" />
								</span>
							{:else}
								<FileIcon size={14} class="shrink-0" aria-hidden="true" />
							{/if}
							<span class="truncate font-medium">
								{block.ref.filename}
							</span>
							<span class="ml-auto flex shrink-0 items-center gap-1">
								{#if commentCount > 0}
									<CommentBadge count={commentCount} />
								{/if}
								{#if view?.fileData}
									<PointBadge
										points={view.fileData.points}
										maxPoints={view.fileData.maxPoints}
										loaded={true}
									/>
								{/if}
							</span>
						{:else}
							{#if block.staffOnly}
								<EyeOffIcon
									size={14}
									class="shrink-0 text-warning-950 dark:text-warning-300"
									aria-hidden="true"
								/>
							{:else}
								<MessageSquareTextIcon
									size={14}
									class="shrink-0 text-surface-800-200"
									aria-hidden="true"
								/>
							{/if}
							<span
								class={cn('truncate', block.staffOnly && 'text-warning-950 dark:text-warning-300')}
							>
								{htmlToPlainText(block.content) || m.composer_comment_block_label()}
							</span>
						{/if}
					</button>
					{#if block.type === 'file'}
						{@const view = fileViews.get(block.id)}
						{@const annotations = view
							? (review.doc.fileAnnotations[view.key] ?? [])
									.filter((annotation) => !isEmptyAnnotation(annotation))
									.toSorted(compareAnnotationPosition)
							: []}
						{#if annotations.length > 0}
							<ul class="list-none space-y-0.5 px-2 pb-2">
								{#each annotations as annotation (annotationId(annotation))}
									{@const annotationTone = tone(annotation)}
									<li>
										<button
											type="button"
											use:rowDraggable={block.id}
											onclick={() => onActivateAnnotation(block.id, annotationId(annotation))}
											class={cn(
												'flex w-full min-w-0 cursor-grab items-center gap-2 rounded-lg px-2 py-1 text-left text-xs outline-none focus-visible:ring-2 focus-visible:ring-focus-ring active:cursor-grabbing',
												toneStyles[annotationTone].bg
											)}
										>
											<span
												class={cn(
													'shrink-0 font-display font-semibold',
													toneStyles[annotationTone].text
												)}
											>
												{toneSymbols[annotationTone]}
											</span>
											<span class="shrink-0 font-display text-surface-600-400">
												{startLine(annotation)}
											</span>
											{#if isStaffOnly(annotation)}
												<EyeOffIcon class="size-3 shrink-0" aria-hidden="true" />
											{/if}
											<span class="truncate text-surface-800-200">
												{htmlToPlainText(contentHtml(annotation))}
											</span>
										</button>
									</li>
								{/each}
							</ul>
						{/if}
					{/if}
				</li>
			{/each}
			{#if dragging && reorder.dropIndex === review.blocks.length}
				<li aria-hidden="true"><div class="h-1 rounded-full bg-primary-500"></div></li>
			{/if}
		</ul>
	{/if}
</div>
