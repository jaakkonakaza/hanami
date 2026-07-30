import { collapsedTemplateLayout, type TemplateRangeView } from './codeblock-model';

type CodeLineRect = { top: number; bottom: number; height: number };

export type ServerAnnotationLayout = {
	id: string;
	endLine: number;
	html: string;
	staffOnly: boolean;
};

/**
 * The block's own geometry, which the server has to restate because no DOM exists yet: `py-4` above
 * the first row, and `text-sm` against `--code-line-height` for the pitch. Rows tile exactly, so a
 * row's height is its pitch and no seam opens between server-rendered highlights.
 * `CodeBlock.line-pitch.browser.test.ts` measures a real block against `serverCodeLayout` and fails
 * if either drifts from the other.
 */
const FIRST_LINE_TOP = 14.08;
const LINE_HEIGHT = 18.5;

/**
 * The comment card's rendered anatomy at prose-sm, measured from the read-only annotation card:
 * border and editor padding come to 48px, a paragraph's line box is 24px,
 * adjacent paragraphs collapse their 0.2em margins to about 3px, headings carry their scaled line
 * box plus the 0.1em bottom margin, and a `pre` adds its own block padding around 24px lines.
 * `CodeBlock.editor-estimate.browser.test.ts` holds each constant against the real card. The wrap
 * column is the one width-dependent value, calibrated at the default pane width: a comment card is
 * user-resizable, so it can only ever be right to within a line box.
 */
const CARD_CHROME = 48;
const PROSE_LINE = 24;
const PARAGRAPH_GAP = 3;
const HEADING_1 = 39;
const HEADING_2 = 31;
const PRE_PADDING = 32;
const STAFF_ONLY_BANNER = 28;
const WRAP_COLUMN = 80;

/**
 * Finer than a display can place a box, and it keeps every emitted `top` short: these numbers go
 * straight into style attributes, so accumulated float noise would be paid for in SSR bytes.
 */
const round = (value: number): number => Math.round(value * 100) / 100;

const matches = (html: string, tag: string): number =>
	html.match(new RegExp(`<${tag}[\\s>]`, 'gi'))?.length ?? 0;

/**
 * Approximate the comment card before a browser exists. The estimate only
 * lives until the first ResizeObserver pass; keeping it close prevents code
 * below a server-rendered comment from overlapping during hydration.
 */
export function estimateEditorHeight(html: string, staffOnly: boolean): number {
	const paragraphCount = matches(html, 'p');
	const heading1Count = matches(html, 'h1');
	const heading2Count = matches(html, 'h2');
	const preBlocks = Array.from(html.matchAll(/<pre(?:\s[^>]*)?>([\s\S]*?)<\/pre>/gi));
	const preHeight = preBlocks.reduce(
		(total, block) => total + PRE_PADDING + ((block[1].match(/\n/g)?.length ?? 0) + 1) * PROSE_LINE,
		0
	);
	const blockCount = paragraphCount + heading1Count + heading2Count + preBlocks.length;
	// An empty comment renders its placeholder paragraph, so a card is never shorter than one line.
	const paragraphs = blockCount === 0 ? 1 : paragraphCount;
	const plainText = html
		.replace(/<pre[\s\S]*?<\/pre>/gi, ' ')
		.replace(/<[^>]*>/g, ' ')
		.replace(/\s+/g, ' ')
		.trim();
	const wrappedLines = Math.max(0, Math.ceil(plainText.length / WRAP_COLUMN) - 1);

	return (
		CARD_CHROME +
		(staffOnly ? STAFF_ONLY_BANNER : 0) +
		paragraphs * PROSE_LINE +
		Math.max(0, paragraphs - 1) * PARAGRAPH_GAP +
		heading1Count * HEADING_1 +
		heading2Count * HEADING_2 +
		preHeight +
		wrappedLines * PROSE_LINE
	);
}

/**
 * Initial line and editor geometry used by SSR and the first hydration frame.
 * Browser measurements replace every value once fonts and real widths exist.
 */
export function serverCodeLayout(
	lineCount: number,
	annotations: ServerAnnotationLayout[],
	templateRanges: TemplateRangeView[] = []
) {
	const editorHeights = Object.fromEntries(
		annotations.map((annotation) => [
			annotation.id,
			estimateEditorHeight(annotation.html, annotation.staffOnly)
		])
	);
	const heightsAfterLine = annotations.reduce<Record<number, number>>((totals, annotation) => {
		totals[annotation.endLine] = (totals[annotation.endLine] ?? 0) + editorHeights[annotation.id];
		return totals;
	}, {});
	const { hiddenLineIndexes, gapAfterLineIndexes } = collapsedTemplateLayout(templateRanges);
	const lineRects: Array<CodeLineRect | undefined> = Array.from({ length: lineCount });
	let precedingEditorHeight = 0;
	let renderedRow = 0;

	for (let index = 0; index < lineCount; index += 1) {
		if (hiddenLineIndexes.has(index)) continue;
		const line = index + 1;
		const top = round(FIRST_LINE_TOP + renderedRow * LINE_HEIGHT + precedingEditorHeight);
		lineRects[index] = { top, bottom: round(top + LINE_HEIGHT), height: LINE_HEIGHT };
		renderedRow += 1;
		precedingEditorHeight += heightsAfterLine[line] ?? 0;
		if (gapAfterLineIndexes.has(index)) renderedRow += 1;
	}

	return { editorHeights, lineRects };
}
