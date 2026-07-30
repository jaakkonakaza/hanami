/**
 * Keeps a composing-surface selection inside one code block or comment editor.
 * Page chrome is not selectable, and inline comment spacers form hard
 * boundaries within code.
 */

const ISLAND_SELECTOR = '.code-block, .tiptap';

function islandOf(node: Node | null): HTMLElement | null {
	if (!node) return null;
	const el = node instanceof HTMLElement ? node : node.parentElement;
	return el?.closest<HTMLElement>(ISLAND_SELECTOR) ?? null;
}

export function installSelectionGuard(doc: Document): () => void {
	const onSelectionChange = () => {
		const sel = doc.getSelection();
		if (!sel || sel.rangeCount === 0 || sel.isCollapsed) return;
		const anchorIsland = islandOf(sel.anchorNode);
		if (!anchorIsland) return;

		const range = sel.getRangeAt(0);
		const forward =
			sel.anchorNode === range.startContainer && sel.anchorOffset === range.startOffset;

		// The selection may extend at most to the edge of the anchor's island.
		let boundary: { node: Node; offset: number } | null = null;
		if (islandOf(sel.focusNode) !== anchorIsland) {
			boundary = forward
				? { node: anchorIsland, offset: anchorIsland.childNodes.length }
				: { node: anchorIsland, offset: 0 };
		}

		// Non-editable spacers for inline comment editors are hard boundaries, so
		// one selection cannot include code from both sides of a comment.
		if (anchorIsland.matches('.code-block')) {
			const clamped = doc.createRange();
			clamped.setStart(range.startContainer, range.startOffset);
			clamped.setEnd(range.endContainer, range.endOffset);
			if (boundary) {
				if (forward) clamped.setEnd(boundary.node, boundary.offset);
				else clamped.setStart(boundary.node, boundary.offset);
			}
			const spacers = Array.from(
				anchorIsland.querySelectorAll<HTMLElement>('div[contenteditable="false"]')
			);
			for (const spacer of forward ? spacers : spacers.reverse()) {
				if (!clamped.intersectsNode(spacer)) continue;
				const parent = spacer.parentNode;
				if (!parent) continue;
				const index = Array.prototype.indexOf.call(parent.childNodes, spacer);
				boundary = forward ? { node: parent, offset: index } : { node: parent, offset: index + 1 };
				break;
			}
		}

		if (!boundary) return;
		// extend() keeps the anchor and moves the focus; the selectionchange it
		// triggers re-runs the guard, which then finds nothing to clamp.
		sel.extend(boundary.node, boundary.offset);
	};
	doc.addEventListener('selectionchange', onSelectionChange);
	return () => doc.removeEventListener('selectionchange', onSelectionChange);
}
