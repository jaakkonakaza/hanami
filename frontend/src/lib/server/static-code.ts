import { highlightToLines } from '$lib/server/highlighter';
import type { StaticCodeBlock } from '$lib/static-code/model';

export async function staticCodeFromSource(
	source: string,
	language: string,
	startLine = 1
): Promise<StaticCodeBlock> {
	const highlighted = await highlightToLines({ code: source, lang: language || 'text' });
	return {
		lines: highlighted.lines.map((line) => ({
			line: line.line + startLine - 1,
			tokens: line.tokens.map((token) => ({
				text: token.text,
				color: highlighted.palette[token.style]?.colorLight ?? null,
				colorDark: highlighted.palette[token.style]?.colorDark ?? null,
				colorGithubLight: highlighted.palette[token.style]?.colorGithubLight ?? null,
				colorGithubDark: highlighted.palette[token.style]?.colorGithubDark ?? null,
				colorCatppuccinLatte: highlighted.palette[token.style]?.colorCatppuccinLatte ?? null,
				colorCatppuccinMocha: highlighted.palette[token.style]?.colorCatppuccinMocha ?? null,
				highlighted: false
			}))
		}))
	};
}
