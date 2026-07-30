import type { SourceRegion } from '$lib/annotations/annotations';

function closestCodeLine(node: Node | null): HTMLElement | null {
	if (!node) return null;
	const element = node instanceof HTMLElement ? node : node.parentElement;
	return element?.closest<HTMLElement>('.code-line') ?? null;
}

function boundaryNode(container: Node, offset: number, direction: 'forward' | 'backward'): Node {
	if (container.nodeType !== Node.ELEMENT_NODE) return container;
	return direction === 'forward'
		? (container.childNodes[offset] ?? container)
		: (container.childNodes[offset - 1] ?? container);
}

function findCodeLine(node: Node, direction: 'forward' | 'backward'): HTMLElement | null {
	let current: Node | null = node;
	while (current && !closestCodeLine(current)) {
		current = direction === 'forward' ? current.nextSibling : current.previousSibling;
	}
	return closestCodeLine(current);
}

export function normalizeSelectionEnd(
	startLine: number,
	endLine: number,
	endColumn: number,
	lineLengths: number[]
): Pick<SourceRegion, 'endLine' | 'endColumn'> {
	if (endLine > startLine && endColumn === 1) {
		return {
			endLine: endLine - 1,
			endColumn: (lineLengths[endLine - 2] ?? 0) + 1
		};
	}
	return { endLine, endColumn };
}

export function codeSelection(code: HTMLElement, lineLengths: number[]): SourceRegion | null {
	const selection = code.ownerDocument.defaultView?.getSelection();
	if (!selection || selection.rangeCount === 0) return null;
	const range = selection.getRangeAt(0).cloneRange();
	if (range.collapsed) return null;

	const inCode = (node: Node) => code.contains(node);
	if (!inCode(range.startContainer) && !inCode(range.endContainer)) return null;
	const forward =
		selection.anchorNode === range.startContainer && selection.anchorOffset === range.startOffset;
	let clamped = false;
	if (!inCode(range.startContainer)) {
		range.setStart(code, 0);
		clamped = true;
	}
	if (!inCode(range.endContainer)) {
		range.setEnd(code, code.childNodes.length);
		clamped = true;
	}

	const crossedSpacers = Array.from(
		code.querySelectorAll<HTMLElement>('div[contenteditable="false"]')
	).filter((spacer) => range.intersectsNode(spacer));
	if (crossedSpacers.length > 0) {
		const spacer = forward ? crossedSpacers[0] : crossedSpacers.at(-1)!;
		const parent = spacer.parentNode;
		if (parent) {
			const index = Array.prototype.indexOf.call(parent.childNodes, spacer);
			if (forward) range.setEnd(parent, index);
			else range.setStart(parent, index + 1);
			clamped = true;
		}
	}
	if (range.collapsed) return null;
	if (clamped) {
		selection.removeAllRanges();
		selection.addRange(range);
	}

	const startLineElement = findCodeLine(
		boundaryNode(range.startContainer, range.startOffset, 'forward'),
		'forward'
	);
	const endLineElement = findCodeLine(
		boundaryNode(range.endContainer, range.endOffset, 'backward'),
		'backward'
	);
	if (!startLineElement || !endLineElement) return null;

	const textOffset = (element: HTMLElement, container: Node, offset: number) => {
		const content = element.querySelector<HTMLElement>('.code-content') ?? element;
		const prefix = code.ownerDocument.createRange();
		prefix.setStart(content, 0);
		prefix.setEnd(container, offset);
		return Math.min(prefix.toString().length, content.textContent?.length ?? 0);
	};
	const startLine = Number(startLineElement.dataset.line);
	const rawEndLine = Number(endLineElement.dataset.line);
	const startColumn = textOffset(startLineElement, range.startContainer, range.startOffset) + 1;
	const rawEndColumn =
		Math.min(
			textOffset(endLineElement, range.endContainer, range.endOffset),
			endLineElement.querySelector<HTMLElement>('.code-content')?.textContent?.length ??
				endLineElement.textContent?.length ??
				0
		) + 1;
	const end = normalizeSelectionEnd(startLine, rawEndLine, rawEndColumn, lineLengths);
	return { startLine, startColumn, ...end };
}
