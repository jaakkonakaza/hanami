import { tick } from 'svelte';
import { annotationId } from '$lib/annotations/annotations';
import type { FocusInfo, HistoryTarget } from '$lib/review/history.svelte';
import type { ReviewState } from '$lib/review/review-state.svelte';
import type { ReviewBlockController } from './review-block-controller.svelte';
import { Selection } from '@tiptap/pm/state';

type HistoryRestore = { focus: FocusInfo; target: HistoryTarget } | null;

type ReviewHistoryControllerOptions = {
	review: ReviewState;
	blocks: ReviewBlockController;
	scrollToBlock: (elementId: string) => void;
	commentsInRail: () => boolean;
	revealRailAnnotation: (id: string) => void;
};

export class ReviewHistoryController {
	readonly #review: ReviewState;
	readonly #blocks: ReviewBlockController;
	readonly #scrollToBlock: (elementId: string) => void;
	readonly #commentsInRail: () => boolean;
	readonly #revealRailAnnotation: (id: string) => void;
	#restoreGeneration = 0;
	#disposed = false;
	readonly #timers = new Set<ReturnType<typeof setTimeout>>();

	constructor(options: ReviewHistoryControllerOptions) {
		this.#review = options.review;
		this.#blocks = options.blocks;
		this.#scrollToBlock = options.scrollToBlock;
		this.#commentsInRail = options.commentsInRail;
		this.#revealRailAnnotation = options.revealRailAnnotation;
		this.#review.history.requestUndo = () => this.undo();
		this.#review.history.requestRedo = () => this.redo();
	}

	undo(): void {
		void this.#apply(this.#review.undo());
	}

	redo(): void {
		void this.#apply(this.#review.redo());
	}

	dispose(): void {
		this.#disposed = true;
		this.#restoreGeneration++;
		for (const timer of this.#timers) clearTimeout(timer);
		this.#timers.clear();
		this.#review.history.requestUndo = null;
		this.#review.history.requestRedo = null;
	}

	async #apply(result: HistoryRestore): Promise<void> {
		if (!result) return;
		const generation = ++this.#restoreGeneration;
		const targetId = result.focus?.targetId ?? result.target?.id ?? null;
		if (targetId === null) return;
		const hostKey =
			Object.entries(this.#review.doc.fileAnnotations).find(([, annotations]) =>
				annotations.some((annotation) => annotationId(annotation) === targetId)
			)?.[0] ?? null;
		if (hostKey !== null) {
			const view = this.#review.fileBlockViews.find((candidate) => candidate.key === hostKey);
			if (view) this.#blocks.collapsedIds.delete(view.block.id);
		}
		await tick();
		if (this.#disposed || generation !== this.#restoreGeneration) return;
		this.#scrollToBlock(hostKey ?? `c-${targetId}`);
		if (hostKey !== null) this.#blocks.flash(hostKey);
		if (hostKey !== null && this.#commentsInRail()) {
			this.#revealRailAnnotation(targetId);
		}
		this.#focusEditor(targetId, result.focus?.selection ?? null, 20, generation);
	}

	#focusEditor(id: string, selection: unknown, attempts: number, generation: number): void {
		if (this.#disposed || generation !== this.#restoreGeneration) return;
		const editor = this.#review.history.editors.get(id)?.();
		if (editor) {
			if (selection != null) {
				try {
					editor.view.dispatch(
						editor.state.tr
							.setSelection(Selection.fromJSON(editor.state.doc, selection))
							.scrollIntoView()
					);
					editor.view.focus();
				} catch {
					editor.commands.focus('end');
				}
			} else {
				editor.view.focus();
			}
			return;
		}
		if (attempts > 0) {
			const timer = setTimeout(() => {
				this.#timers.delete(timer);
				this.#focusEditor(id, selection, attempts - 1, generation);
			}, 25);
			this.#timers.add(timer);
		}
	}
}
