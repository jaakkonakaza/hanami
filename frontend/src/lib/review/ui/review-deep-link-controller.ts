import { tick } from 'svelte';
import {
	anchorElementId,
	annotationHostKey,
	elementWhenReady,
	parseDeepLinkAnchor,
	revealAnnotationComment
} from '$lib/review/deep-link';
import type { ReviewState } from '$lib/review/review-state.svelte';
import type { ReviewBlockController } from './review-block-controller.svelte';

type ReviewDeepLinkControllerOptions = {
	review: ReviewState;
	blocks: ReviewBlockController;
	scrollToBlock: (elementId: string) => void;
	commentsInRail: () => boolean;
	focusRailAnnotation: (id: string) => Promise<void>;
};

export class ReviewDeepLinkController {
	readonly #review: ReviewState;
	readonly #blocks: ReviewBlockController;
	readonly #scrollToBlock: (elementId: string) => void;
	readonly #commentsInRail: () => boolean;
	readonly #focusRailAnnotation: (id: string) => Promise<void>;

	constructor(options: ReviewDeepLinkControllerOptions) {
		this.#review = options.review;
		this.#blocks = options.blocks;
		this.#scrollToBlock = options.scrollToBlock;
		this.#commentsInRail = options.commentsInRail;
		this.#focusRailAnnotation = options.focusRailAnnotation;
	}

	async open(hash: string): Promise<void> {
		const anchor = parseDeepLinkAnchor(hash);
		if (!anchor) return;
		const elementId = anchorElementId(anchor);
		if (anchor.kind === 'file') {
			const view = this.#review.fileBlockViews.find((candidate) => candidate.key === anchor.id);
			if (!view) return;
			this.#blocks.collapsedIds.delete(view.block.id);
			await this.#review.loadFile(view.block.ref);
			await tick();
			if ((await elementWhenReady(elementId)) === null) return;
			this.#scrollToBlock(elementId);
			this.#blocks.flash(view.key);
			return;
		}
		if (anchor.kind === 'annotation') {
			await this.#openAnnotation(anchor.id, elementId);
			return;
		}
		if ((await elementWhenReady(elementId)) !== null) this.#scrollToBlock(elementId);
	}

	async #openAnnotation(id: string, elementId: string): Promise<void> {
		const hostKey = annotationHostKey(this.#review.doc.fileAnnotations, id);
		if (hostKey === undefined) return;
		const view = this.#review.fileBlockViews.find((candidate) => candidate.key === hostKey);
		if (view) {
			this.#blocks.collapsedIds.delete(view.block.id);
			await this.#review.loadFile(view.block.ref);
			await tick();
		}
		if (!this.#commentsInRail()) {
			await revealAnnotationComment(id);
			return;
		}
		if ((await elementWhenReady(elementId)) === null) return;
		this.#scrollToBlock(elementId);
		this.#blocks.flash(hostKey);
		await this.#focusRailAnnotation(id);
	}
}
