import { tick } from 'svelte';
import { SvelteSet } from 'svelte/reactivity';
import { m } from '$lib/paraglide/messages';
import { fileBaseId, fileKey, pin, type FileLocator } from '$lib/submissions/model/file-ref';
import type { FileBlockView, ReviewState } from '$lib/review/review-state.svelte';
import type { ReviewRemovalPrompt } from '$lib/review/review-workspace';

export class ReviewBlockController {
	readonly collapsedIds = new SvelteSet<string>();
	readonly filterState = $state({ text: '' });
	highlightKey = $state<string | null>(null);
	focusCommentId = $state<string | null>(null);
	removal = $state<ReviewRemovalPrompt | null>(null);
	treeRevealRequest = $state<{ blockId: string | null; token: number }>({
		blockId: null,
		token: 0
	});

	#flashTimeout: ReturnType<typeof setTimeout> | undefined;

	constructor(
		private readonly review: ReviewState,
		private readonly scrollToBlock: (elementId: string) => void
	) {}

	dispose() {
		clearTimeout(this.#flashTimeout);
	}

	flash(key: string) {
		this.highlightKey = key;
		clearTimeout(this.#flashTimeout);
		this.#flashTimeout = setTimeout(() => {
			this.highlightKey = null;
		}, 1200);
	}

	async activateFile(target: string | FileLocator) {
		const view =
			typeof target === 'string'
				? this.review.openStates.get(target) === 'open' ||
					this.review.openStates.get(target) === 'loading'
					? this.review.fileBlockViews.find(
							(candidate) => fileBaseId(candidate.block.ref) === target
						)
					: undefined
				: this.viewsForLocator(target)[0];
		if (view) {
			this.collapsedIds.delete(view.block.id);
			await tick();
			this.scrollToBlock(view.key);
			this.flash(view.key);
			return;
		}
		if (typeof target === 'string' && this.review.openStates.get(target) !== undefined) return;
		const key = await this.review.openFile(target);
		if (key === null) return;
		await tick();
		this.scrollToBlock(key);
		this.flash(key);
	}

	requestRemove(views: FileBlockView[]) {
		if (views.length === 0) return;
		const total = views.reduce((sum, view) => sum + this.review.annotationCount(view.key), 0);
		if (total === 0) {
			this.removeViews(views, false);
			return;
		}
		this.removal = {
			title:
				views.length === 1
					? m.composer_remove_title({ filename: views[0].block.ref.filename })
					: m.composer_remove_all_title({ files: views.length }),
			body:
				views.length === 1
					? m.composer_remove_body({ count: total })
					: m.composer_remove_all_body({ count: total }),
			keep: () => {
				this.removeViews(views, false);
				this.removal = null;
			},
			remove: () => {
				this.removeViews(views, true);
				this.removal = null;
			}
		};
	}

	closeEmptyFiles() {
		this.requestRemove(
			this.review.fileBlockViews.filter((view) => this.review.annotationCount(view.key) === 0)
		);
	}

	viewsForTarget(target: string | FileLocator) {
		return typeof target === 'string'
			? this.review.fileBlockViews.filter((view) => fileBaseId(view.block.ref) === target)
			: this.viewsForLocator(target);
	}

	async addComment(index: number) {
		const block = this.review.addCommentBlock(index);
		this.focusCommentId = block.id;
		await tick();
		this.scrollToBlock(`c-${block.id}`);
	}

	async addVersionBlock(view: FileBlockView, exerciseId: number, submissionId: number) {
		const index = this.review.blocks.findIndex((block) => block.id === view.block.id);
		const ref = pin(view.block.ref, exerciseId, submissionId);
		const block = this.review.addFileBlock(ref, index === -1 ? undefined : index + 1);
		if (!block) return;
		this.review.prefetch([block.ref]);
		await tick();
		const key = fileKey(block.ref);
		this.scrollToBlock(key);
		this.flash(key);
	}

	async activateSubmission(base: FileLocator, exerciseId: number, submissionId: number) {
		const ref = pin(base, exerciseId, submissionId);
		const key = fileKey(ref);
		const existing = this.review.fileBlockViews.find((view) => view.key === key)?.block;
		const block = existing ?? this.review.addFileBlock(ref);
		if (!block) return;
		if (!existing) this.review.prefetch([block.ref]);
		await tick();
		const view = this.review.fileBlockViews.find((candidate) => candidate.block.id === block.id);
		if (!view) return;
		this.scrollToBlock(view.key);
		this.flash(view.key);
	}

	revealFileInTree(blockId: string) {
		this.filterState.text = '';
		this.treeRevealRequest = { blockId, token: this.treeRevealRequest.token + 1 };
	}

	async activateBlock(blockId: string) {
		const block = this.review.blocks.find((candidate) => candidate.id === blockId);
		if (!block) return;
		if (block.type === 'file') {
			const view = this.review.fileBlockViews.find((candidate) => candidate.block.id === blockId);
			if (!view) return;
			this.collapsedIds.delete(blockId);
			await tick();
			this.scrollToBlock(view.key);
			this.flash(view.key);
			return;
		}
		this.scrollToBlock(`c-${blockId}`);
	}

	private removeViews(views: FileBlockView[], deleteAnnotations: boolean) {
		for (const view of views) {
			this.review.removeFileBlock(view.block.id, { deleteAnnotations });
			this.collapsedIds.delete(view.block.id);
		}
	}

	private viewsForLocator(target: FileLocator) {
		return this.review.fileBlockViews.filter(
			(view) =>
				fileBaseId(view.block.ref) === fileBaseId(target) &&
				(target.exerciseId == null || view.block.ref.exerciseId === target.exerciseId)
		);
	}
}
