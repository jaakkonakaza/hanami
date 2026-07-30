import type { HighlightLine, HighlightStyle, LineData } from './highlight-model';

export type CodeLine = Omit<HighlightLine, 'tokens'> & {
	tokens: HighlightLine['tokens'];
	length: number;
};

export type TemplateRange = {
	startIdx: number;
	endIdx: number;
	firstContentIdx: number;
	lastContentIdx: number;
};

export type TemplateRangeView = TemplateRange & {
	key: string;
	collapsible: boolean;
	collapsed: boolean;
	hiddenLineCount: number;
};

export function collapsedTemplateLayout(ranges: TemplateRangeView[]): {
	hiddenLineIndexes: Set<number>;
	gapAfterLineIndexes: Set<number>;
} {
	const hiddenLineIndexes = new Set<number>();
	const gapAfterLineIndexes = new Set<number>();
	for (const range of ranges) {
		if (!range.collapsed) continue;
		gapAfterLineIndexes.add(range.firstContentIdx);
		for (let index = range.startIdx; index <= range.endIdx; index += 1) {
			if (index !== range.firstContentIdx && index !== range.lastContentIdx) {
				hiddenLineIndexes.add(index);
			}
		}
	}
	return { hiddenLineIndexes, gapAfterLineIndexes };
}

export function codeLines(source: LineData): CodeLine[] {
	return source.lines.map((line) => {
		const tokens = line.tokens.map((token) => ({ ...token }));
		return {
			line: line.line,
			isTemplate: line.isTemplate,
			tokens,
			length: tokens.reduce((length, token) => length + token.text.length, 0)
		};
	});
}

export function syntaxPaletteCss(paletteClass: string, palette: HighlightStyle[]): string {
	return palette
		.map((style, index) => {
			const light = style.colorLight ?? 'inherit';
			const dark = style.colorDark ?? 'inherit';
			return `.${paletteClass} .syntax-${index}{--color-vitesse-light:${light};--color-vitesse-dark:${dark};--color-github-light:${style.colorGithubLight ?? light};--color-github-dark:${style.colorGithubDark ?? dark};--color-catppuccin-latte:${style.colorCatppuccinLatte ?? light};--color-catppuccin-mocha:${style.colorCatppuccinMocha ?? dark}}`;
		})
		.join('');
}

export function templateRanges(lines: CodeLine[]): TemplateRange[] {
	const ranges: TemplateRange[] = [];
	let startIdx: number | null = null;
	const addRange = (rangeStartIdx: number, rangeEndIdx: number) => {
		const firstContentOffset = lines
			.slice(rangeStartIdx, rangeEndIdx + 1)
			.findIndex((line) => line.tokens.some((token) => token.text.trim().length > 0));
		if (firstContentOffset < 0) return;
		let lastContentIdx = rangeEndIdx;
		while (!lines[lastContentIdx].tokens.some((token) => token.text.trim().length > 0)) {
			lastContentIdx -= 1;
		}
		ranges.push({
			startIdx: rangeStartIdx,
			endIdx: rangeEndIdx,
			firstContentIdx: rangeStartIdx + firstContentOffset,
			lastContentIdx
		});
	};

	for (const [index, line] of lines.entries()) {
		if (line.isTemplate && startIdx === null) startIdx = index;
		if (!line.isTemplate && startIdx !== null) {
			addRange(startIdx, index - 1);
			startIdx = null;
		}
	}
	if (startIdx !== null) addRange(startIdx, lines.length - 1);

	return ranges;
}
