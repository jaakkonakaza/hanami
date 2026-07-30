import type { SourceExcerpt, SourceRegion } from '$lib/annotations/annotations';
import type { LineData } from '$lib/files/highlight-model';
import type { StaticCodeBlock } from './model';

export function staticCodeForRegion(
	code: LineData,
	region: SourceRegion,
	context = 2
): StaticCodeBlock {
	const regionEndLine = region.endLine ?? region.startLine;
	const from = Math.max(0, region.startLine - 1 - context);
	const to = Math.min(code.lines.length - 1, regionEndLine - 1 + context);
	return {
		lines: code.lines.slice(from, to + 1).map((lineData) => {
			let highlightStart = -1;
			let highlightEnd = -1;
			if (lineData.line >= region.startLine && lineData.line <= regionEndLine) {
				highlightStart = lineData.line === region.startLine ? (region.startColumn ?? 1) - 1 : 0;
				highlightEnd =
					lineData.line === regionEndLine && region.endColumn != null
						? region.endColumn - 1
						: Infinity;
			}

			const tokens = [];
			let column = 0;
			for (const token of lineData.tokens) {
				const style = code.palette[token.style];
				const start = column;
				const end = column + token.text.length;
				column = end;
				const segments = [
					{ from: start, to: Math.min(end, Math.max(start, highlightStart)), highlighted: false },
					{
						from: Math.max(start, highlightStart),
						to: Math.min(end, highlightEnd),
						highlighted: true
					},
					{
						from: Math.max(start, Math.min(end, highlightEnd)),
						to: end,
						highlighted: false
					}
				];
				for (const segment of segments) {
					if (segment.to <= segment.from) continue;
					tokens.push({
						text: token.text.slice(segment.from - start, segment.to - start),
						color: style?.colorLight ?? null,
						colorDark: style?.colorDark ?? null,
						colorGithubLight: style?.colorGithubLight ?? null,
						colorGithubDark: style?.colorGithubDark ?? null,
						colorCatppuccinLatte: style?.colorCatppuccinLatte ?? null,
						colorCatppuccinMocha: style?.colorCatppuccinMocha ?? null,
						highlighted: segment.highlighted
					});
				}
			}
			return { line: lineData.line, tokens };
		})
	};
}

/** Builds the highlighted block used to render a raw source excerpt. */
export function staticCodeForExcerpt(
	code: LineData,
	excerpt: SourceExcerpt,
	region: SourceRegion
): StaticCodeBlock {
	const relativeRegion: SourceRegion = {
		startLine: region.startLine - excerpt.firstLine + 1,
		...(region.startColumn !== undefined ? { startColumn: region.startColumn } : {}),
		...(region.endLine !== undefined ? { endLine: region.endLine - excerpt.firstLine + 1 } : {}),
		...(region.endColumn !== undefined ? { endColumn: region.endColumn } : {})
	};
	const block = staticCodeForRegion(code, relativeRegion, code.lines.length);
	return {
		lines: block.lines.map((line) => ({
			...line,
			line: line.line + excerpt.firstLine - 1
		}))
	};
}
