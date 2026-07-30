import {
	draggable,
	dropTargetForElements,
	monitorForElements
} from '@atlaskit/pragmatic-drag-and-drop/element/adapter';
import { setCustomNativeDragPreview } from '@atlaskit/pragmatic-drag-and-drop/element/set-custom-native-drag-preview';
import { pointerOutsideOfPreview } from '@atlaskit/pragmatic-drag-and-drop/element/pointer-outside-of-preview';
import { combine } from '@atlaskit/pragmatic-drag-and-drop/combine';
import { cn } from '$lib/utils/tailwind';
import { m } from '$lib/paraglide/messages';
import type { ReviewState } from '$lib/review/review-state.svelte';

type ReorderOptions = {
	dragType: string;
	rows: () => HTMLElement[];
	dropTarget: () => HTMLElement | null;
	scroll: { element: () => HTMLElement | null };
	edgePx: number;
	maxStepPx: number;
	onDropped?: (blockId: string) => void;
};

export function createBlockReorder(review: ReviewState, options: ReorderOptions) {
	let dragId = $state<string | null>(null);
	let dropIndex = $state<number | null>(null);
	let lastClientY = 0;
	let scrollRaf = 0;

	function updateDropIndex(clientY: number) {
		const rows = options.rows();
		let index = rows.length;
		for (let i = 0; i < rows.length; i++) {
			const rect = rows[i].getBoundingClientRect();
			if (clientY < rect.top + rect.height / 2) {
				index = i;
				break;
			}
		}
		const from = review.blocks.findIndex((block) => block.id === dragId);
		dropIndex = from !== -1 && (index === from || index === from + 1) ? null : index;
	}

	function edgeScrollStep() {
		scrollRaf = 0;
		if (dragId === null) return;
		const { edgePx, maxStepPx } = options;
		const el = options.scroll.element();
		if (!el) return;
		const rect = el.getBoundingClientRect();
		const top = rect.top;
		const bottom = rect.bottom;
		const scrollBy = (step: number) => {
			const before = el.scrollTop;
			el.scrollTop += step;
			return el.scrollTop !== before;
		};
		let step = 0;
		if (lastClientY < top + edgePx) {
			step = -Math.ceil(((top + edgePx - lastClientY) / edgePx) * maxStepPx);
		} else if (lastClientY > bottom - edgePx) {
			step = Math.ceil(((lastClientY - (bottom - edgePx)) / edgePx) * maxStepPx);
		}
		if (step !== 0 && scrollBy(step)) updateDropIndex(lastClientY);
		scrollRaf = requestAnimationFrame(edgeScrollStep);
	}

	function stopEdgeScroll() {
		if (scrollRaf !== 0) cancelAnimationFrame(scrollRaf);
		scrollRaf = 0;
	}

	function buildPreview(blockId: string): HTMLElement {
		const block = review.blocks.find((candidate) => candidate.id === blockId);
		const bar = document.createElement('div');
		bar.className = cn(
			'flex items-center gap-1.5 rounded-lg border px-3 py-1.5 text-sm font-semibold shadow-lg',
			block?.type === 'file'
				? 'border-surface-300-700 bg-primary-100 text-surface-950 dark:bg-primary-950 dark:text-surface-50'
				: 'border-surface-300-700 bg-surface-100 text-surface-800 dark:bg-surface-900 dark:text-surface-200'
		);
		bar.textContent =
			block?.type === 'file' ? block.ref.filename : m.composer_comment_block_label();
		return bar;
	}

	function makeDraggable(source: HTMLElement, blockId: string): () => void {
		return draggable({
			element: source,
			getInitialData: () => ({ type: options.dragType, id: blockId }),
			onGenerateDragPreview: ({ nativeSetDragImage }) => {
				setCustomNativeDragPreview({
					nativeSetDragImage,
					getOffset: pointerOutsideOfPreview({ x: '12px', y: '8px' }),
					render: ({ container }) => {
						container.append(buildPreview(blockId));
					}
				});
			}
		});
	}

	function monitor(): () => void {
		const target = options.dropTarget();
		if (!target) return () => {};
		const cleanup = combine(
			dropTargetForElements({
				element: target,
				canDrop: ({ source }) => source.data.type === options.dragType
			}),
			monitorForElements({
				canMonitor: ({ source }) => source.data.type === options.dragType,
				onDragStart: ({ source, location }) => {
					dragId = source.data.id as string;
					lastClientY = location.current.input.clientY;
					updateDropIndex(lastClientY);
					if (scrollRaf === 0) scrollRaf = requestAnimationFrame(edgeScrollStep);
				},
				onDrag: ({ location }) => {
					lastClientY = location.current.input.clientY;
					updateDropIndex(lastClientY);
				},
				onDrop: ({ location }) => {
					stopEdgeScroll();
					// A cancelled drag (Escape / dropped outside) reports no drop
					// targets; only a real drop commits the move. Recompute the
					// boundary from the drop's own position: onDrag publishes are
					// frame-deferred, so the cached index can lag one frame behind.
					const droppedId = dragId;
					if (location.current.dropTargets.length > 0 && droppedId !== null) {
						updateDropIndex(location.current.input.clientY);
						const from = review.blocks.findIndex((block) => block.id === droppedId);
						if (from !== -1 && dropIndex !== null) {
							const to = dropIndex > from ? dropIndex - 1 : dropIndex;
							review.moveBlock(droppedId, to);
						}
					}
					dragId = null;
					dropIndex = null;
					if (droppedId !== null) options.onDropped?.(droppedId);
				}
			})
		);
		return () => {
			stopEdgeScroll();
			cleanup();
		};
	}

	return {
		get dragId() {
			return dragId;
		},
		get dropIndex() {
			return dropIndex;
		},
		get dragging() {
			return dragId !== null;
		},
		makeDraggable,
		monitor
	};
}
