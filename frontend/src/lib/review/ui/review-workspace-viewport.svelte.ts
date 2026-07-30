import type { Block } from '$lib/documents/schema';
import { createScrollSpy } from '$lib/utils/scroll-spy';
import { SvelteSet } from 'svelte/reactivity';

type ReviewWorkspaceScrollSpyOptions = {
	blockIds: readonly string[];
	lockedId: string | null;
	onactive: (id: string) => void;
	onsettled: () => void;
};

const reviewWorkspaceScrollSpy = createScrollSpy<ReviewWorkspaceScrollSpyOptions>({
	itemIds: (options) => options.blockIds,
	itemElement: (node, id) => {
		const block = node.querySelector<HTMLElement>(`[data-block-id="${CSS.escape(id)}"]`);
		return block?.querySelector<HTMLElement>('[data-review-scroll-anchor]') ?? block;
	}
});

function commonAncestor(elements: HTMLElement[]): HTMLElement | null {
	let candidate = elements[0]?.parentElement ?? null;
	while (candidate) {
		const current = candidate;
		if (elements.every((element) => current.contains(element))) return current;
		candidate = current.parentElement;
	}
	return null;
}

export class ReviewWorkspaceViewport {
	readonly #blocks: () => Block[];

	editorFocused = $state(false);
	focusedBlockId = $state<string | null>(null);
	visibleBlockId = $state<string | null>(null);
	visibleFileBlockId = $state<string | null>(null);
	/**
	 * Until the scroll tracker's first report the selection is structural: nothing has scrolled, so
	 * the first block is what the tracker will say, and the server render needs the same answer to
	 * show the outline and file tree with a selection. After the first report the tracker's word stands:
	 * no file in view means no selection, not a jump back to the first one.
	 */
	#observed = $state(false);

	constructor(blocks: () => Block[]) {
		this.#blocks = blocks;
	}

	get activeBlockId(): string | null {
		if (this.focusedBlockId !== null) return this.focusedBlockId;
		if (this.visibleBlockId !== null) return this.visibleBlockId;
		return this.#observed ? null : (this.#blocks()[0]?.id ?? null);
	}

	get activeFileBlockId(): string | null {
		if (
			this.focusedBlockId !== null &&
			this.#blocks().some((block) => block.id === this.focusedBlockId && block.type === 'file')
		) {
			return this.focusedBlockId;
		}
		if (this.visibleFileBlockId !== null) return this.visibleFileBlockId;
		return this.#observed
			? null
			: (this.#blocks().find((block) => block.type === 'file')?.id ?? null);
	}

	updateFocus(): void {
		const active = document.activeElement;
		this.editorFocused =
			active instanceof HTMLElement &&
			active.closest('[contenteditable="true"], input, textarea') !== null;
		const card = active instanceof HTMLElement ? active.closest('[data-block-id]') : null;
		const blockId = card?.getAttribute('data-block-id') ?? null;
		this.focusedBlockId =
			blockId !== null && this.#blocks().some((block) => block.id === blockId) ? blockId : null;
	}

	observe(blockIds: string[]): () => void {
		const elements = blockIds
			.map((id) => document.querySelector(`[data-block-id="${CSS.escape(id)}"]`))
			.filter((element): element is HTMLElement => element instanceof HTMLElement);
		const root = commonAncestor(elements);
		if (!root) {
			this.visibleBlockId = null;
			this.visibleFileBlockId = null;
			return () => {};
		}
		const fileIds = new SvelteSet(
			this.#blocks()
				.filter((block) => block.type === 'file')
				.map((block) => block.id)
		);

		const tracker = reviewWorkspaceScrollSpy(root, {
			blockIds,
			lockedId: null,
			onactive: (id) => {
				this.#observed = true;
				this.visibleBlockId = id;
				this.visibleFileBlockId = fileIds.has(id) ? id : null;
			},
			onsettled: () => undefined
		});
		return () => tracker?.destroy?.();
	}
}
