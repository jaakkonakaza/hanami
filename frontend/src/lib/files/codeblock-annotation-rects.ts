/**
 * Annotation highlights are drawn as up to three absolutely positioned pieces per annotation: the
 * first line's tail, one block covering the whole middle, and the last line's head. Horizontal
 * extents are measured from the rendered text rather than counted in characters, so proportional
 * glyphs, tabs and wide Unicode land in the right place.
 */

type CornerStyle = 'extern' | 'intern' | 'flat';

/** Corner treatment for one vertical edge of a piece, looking at the piece above and below. */
type EdgeStyle = { top: CornerStyle; bottom: CornerStyle };

export type AnnotationSpan = { left: number; right: number; top: number; height: number };

export type AnnotationPiece = AnnotationSpan & {
	/** Left edge, so `intern` means the neighbouring piece starts further left. */
	start: EdgeStyle;
	/** Right edge, so `intern` means the neighbouring piece ends further right. */
	end: EdgeStyle;
};

type DecomposedSpan = AnnotationSpan & { empty?: boolean };

/**
 * Classifies each piece's corners against its neighbours, after Monaco's selection overlay.
 * `extern` rounds the corner outward, `intern` needs a concave fillet drawn outside the edge, and
 * `flat` leaves the edge square because the neighbour lines up with it.
 */
export function cornerStyles(spans: readonly AnnotationSpan[], epsilon: number): AnnotationPiece[] {
	return spans.map((span, index) => {
		const previous = spans[index - 1];
		const next = spans[index + 1];
		const start: EdgeStyle = { top: 'extern', bottom: 'extern' };
		const end: EdgeStyle = { top: 'extern', bottom: 'extern' };

		if (previous) {
			if (Math.abs(span.left - previous.left) < epsilon) start.top = 'flat';
			else if (span.left > previous.left) start.top = 'intern';

			if (Math.abs(span.right - previous.right) < epsilon) end.top = 'flat';
			else if (previous.left < span.right && span.right < previous.right) end.top = 'intern';
		}

		if (next) {
			if (Math.abs(span.left - next.left) < epsilon) start.bottom = 'flat';
			else if (next.left < span.left && span.left < next.right) start.bottom = 'intern';

			if (Math.abs(span.right - next.right) < epsilon) end.bottom = 'flat';
			else if (span.right < next.right) end.bottom = 'intern';
		}

		return { ...span, start, end };
	});
}

export type AnnotationRegion = {
	id: string;
	startLine: number;
	startColumn: number;
	endLine: number;
	endColumn: number;
};

type LineTop = { top: number; height: number };

/** One Range serves every measurement. Measurement cost is dominated by the forced-layout
 *  rect reads, not by this allocation, but reusing it keeps the garbage down. */
let scratchRange: Range | null = null;

function rangeIn(document: Document): Range {
	scratchRange ??= document.createRange();
	return scratchRange;
}

/** Maps a 0-based character offset to a position inside the line's rendered text nodes. */
function textPosition(content: Node, offset: number): { node: Node; offset: number } {
	const walker = content.ownerDocument!.createTreeWalker(content, NodeFilter.SHOW_TEXT);
	let remaining = offset;
	let last: Node = content;
	let lastLength = 0;
	while (walker.nextNode()) {
		const node = walker.currentNode;
		const length = node.nodeValue?.length ?? 0;
		if (remaining <= length) return { node, offset: remaining };
		remaining -= length;
		last = node;
		lastLength = length;
	}
	return last === content ? { node: content, offset: 0 } : { node: last, offset: lastLength };
}

function horizontalExtent(
	content: HTMLElement,
	from: number,
	to: number
): { left: number; right: number } | null {
	const range = rangeIn(content.ownerDocument);
	const start = textPosition(content, from);
	const end = textPosition(content, to);
	range.setStart(start.node, start.offset);
	range.setEnd(end.node, end.offset);
	const rect = range.getBoundingClientRect();
	if (rect.width === 0 && rect.height === 0) return null;
	return { left: rect.left, right: rect.right };
}

/**
 * Splits a region into one span per line, so each row is only as wide as the text it covers and the
 * highlight follows the code's ragged edge. `spanFor` supplies each line's extent, so the same
 * decomposition serves both the measured and the estimated placement.
 *
 * Rows are stretched to meet the row below when they are visually adjacent, which closes the gap
 * between line boxes without overlapping (overlap would double the translucent fill at the seam).
 */
function decomposeRegion(
	region: AnnotationRegion,
	spanFor: (line: number, from: number, to: number) => DecomposedSpan | null,
	emptyLineOverlap: number
): AnnotationSpan[] {
	const singleLine = region.startLine === region.endLine;
	const spans: DecomposedSpan[] = [];
	for (let line = region.startLine; line <= region.endLine; line += 1) {
		const from = line === region.startLine ? region.startColumn : 1;
		const to = line === region.endLine && !singleLine ? region.endColumn : END;
		const span = spanFor(
			line,
			from,
			line === region.startLine && singleLine ? region.endColumn : to
		);
		if (span) spans.push(span);
	}

	const connectedSpans = spans.map((span, index): AnnotationSpan => {
		let right = span.right;
		if (span.empty) {
			const previous = spans.slice(0, index).findLast((candidate) => !candidate.empty);
			const next = spans.slice(index + 1).find((candidate) => !candidate.empty);
			if (previous) right = Math.max(right, previous.left + emptyLineOverlap);
			if (next) right = Math.max(right, next.left + emptyLineOverlap);
		}
		return { left: span.left, right, top: span.top, height: span.height };
	});

	return connectedSpans.map((span, index) => {
		const next = connectedSpans[index + 1];
		if (!next) return span;
		const gap = next.top - (span.top + span.height);
		return gap > 0 && gap < LINE_GAP_TOLERANCE ? { ...span, height: next.top - span.top } : span;
	});
}

/** Largest gap between line boxes still treated as one continuous highlight. */
const LINE_GAP_TOLERANCE = 4;

/** Column bound standing for "to the end of the line". */
const END = Number.MAX_SAFE_INTEGER;

/**
 * Measures one annotation from the rendered text. Ranges never span lines, which keeps the sticky
 * line-number pseudo-element and the newlines between lines out of the geometry.
 */
export function measureAnnotationSpans(
	origin: { left: number },
	lineContents: Array<HTMLElement | undefined>,
	lineRects: Array<LineTop | undefined>,
	region: AnnotationRegion
): AnnotationSpan[] {
	let characterWidth = ESTIMATED_CHARACTER_WIDTH;
	for (const content of lineContents) {
		if (!content?.textContent) continue;
		const extent = horizontalExtent(content, 0, 1);
		if (extent && extent.right > extent.left) {
			characterWidth = extent.right - extent.left;
			break;
		}
	}

	return decomposeRegion(
		region,
		(line, fromColumn, toColumn) => {
			const index = line - 1;
			const content = lineContents[index];
			const rect = lineRects[index];
			if (!content || !rect) return null;
			const length = content.textContent?.length ?? 0;
			if (length === 0) {
				const contentRect = content.getBoundingClientRect();
				const left = contentRect.left - origin.left;
				return {
					left,
					right: left + characterWidth,
					top: rect.top,
					height: rect.height,
					empty: true
				};
			}
			const from = Math.min(fromColumn - 1, length);
			const to = Math.min(toColumn - 1, length);
			const extent = horizontalExtent(content, from, to);
			if (!extent) return null;
			return {
				left: extent.left - origin.left,
				right: extent.right - origin.left,
				top: rect.top,
				height: rect.height
			};
		},
		characterWidth
	);
}

/** Monospace advance used only to place highlights before a browser has measured anything. */
const ESTIMATED_CHARACTER_WIDTH = 8.4;
/** Mirrors `--code-gutter` in code.css. A browser test asserts the two stay equal. */
export const GUTTER_WIDTH = 58.24;

/**
 * Places highlights from column arithmetic for the server render. The estimate only lives until the
 * first measurement pass, so being approximately wrong here is harmless; it exists to stop
 * annotations popping in on hydration.
 */
export function estimateAnnotationSpans(
	lineRects: Array<LineTop | undefined>,
	lineLengths: Array<number | undefined>,
	region: AnnotationRegion
): AnnotationSpan[] {
	const columnX = (column: number) => GUTTER_WIDTH + (column - 1) * ESTIMATED_CHARACTER_WIDTH;
	return decomposeRegion(
		region,
		(line, fromColumn, toColumn) => {
			const rect = lineRects[line - 1];
			if (!rect) return null;
			const lineLength = lineLengths[line - 1] ?? 0;
			if (lineLength === 0) {
				return {
					left: columnX(1),
					right: columnX(2),
					top: rect.top,
					height: rect.height,
					empty: true
				};
			}
			const to = Math.min(toColumn, lineLength + 1);
			if (to <= fromColumn) return null;
			return { left: columnX(fromColumn), right: columnX(to), top: rect.top, height: rect.height };
		},
		ESTIMATED_CHARACTER_WIDTH
	);
}
