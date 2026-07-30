export type CodeLineRect = { top: number; bottom: number; height: number };
export type CodeLayout = {
	lineRects: Array<CodeLineRect | undefined>;
	editorHeights: Record<string, number>;
};

type CodeLayoutContainer = {
	querySelectorAll<T extends Element = Element>(selectors: string): ArrayLike<T>;
};

type CodeLineElement = Pick<HTMLElement, 'getBoundingClientRect'>;

/**
 * Read from the DOM once per pass and handed in, so this stays testable in node. `lineHeight` is the
 * pitch rather than a line's own height: `.code-line` is inline, so its box is the font's content
 * area, which is taller than the pitch and would leave every highlight row overlapping the next.
 */
export type CodeLineMetrics = { originTop: number; lineHeight: number };

export function measuredCodeLayout(
	container: CodeLayoutContainer,
	lineElements: Array<CodeLineElement | undefined>,
	metrics: CodeLineMetrics
): CodeLayout {
	const lineRects = Array.from({ length: lineElements.length }, (_, index) => {
		const element = lineElements[index];
		if (!element) return undefined;
		const top = element.getBoundingClientRect().top - metrics.originTop;
		return { top, bottom: top + metrics.lineHeight, height: metrics.lineHeight };
	});
	const editorHeights = Object.fromEntries(
		Array.from(container.querySelectorAll<HTMLElement>('.editor-wrapper')).flatMap((element) => {
			const id = element.dataset.annotationId;
			return id ? [[id, element.offsetHeight]] : [];
		})
	);
	return { lineRects, editorHeights };
}

export function lineRectsChanged(
	current: Array<CodeLineRect | undefined>,
	next: Array<CodeLineRect | undefined>
): boolean {
	if (current.length !== next.length) return true;
	return next.some((rect, index) => {
		const previous = current[index];
		return (
			(rect === undefined) !== (previous === undefined) ||
			(rect !== undefined && (rect.top !== previous?.top || rect.height !== previous.height))
		);
	});
}

export function editorHeightsChanged(
	current: Record<string, number>,
	next: Record<string, number>
): boolean {
	const currentIds = Object.keys(current);
	return (
		Object.keys(next).length !== currentIds.length ||
		currentIds.some((id) => current[id] !== next[id])
	);
}
