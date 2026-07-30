import * as v from 'valibot';
import {
	SOURCE_EXCERPT_LIMITS,
	sourceExcerptContainsRegion,
	sourceExcerptSchema,
	sourceLanguageSchema,
	sourceRegionSchema,
	type SourceExcerpt,
	type SourceRegion
} from '$lib/annotations/annotations';
import type { LineData } from '$lib/files/highlight-model';

const SOURCE_EXCERPT_MAX_LINES = 5;
const SOURCE_EXCERPT_MAX_CHARS = 240;

type SourceLines = {
	firstLine: number;
	lines: string[];
};

function linesFrom(source: string | LineData): SourceLines {
	if (typeof source === 'string') {
		return {
			firstLine: 1,
			lines: source.replaceAll('\r\n', '\n').replaceAll('\r', '\n').split('\n')
		};
	}
	const firstLine = source.lines[0]?.line ?? 1;
	return {
		firstLine,
		lines: source.lines.map((line) => line.tokens.map((token) => token.text).join(''))
	};
}

function excerptLength(lines: readonly string[], from: number, to: number): number {
	let length = Math.max(0, to - from);
	for (let index = from; index <= to; index += 1) length += lines[index]?.length ?? 0;
	return length;
}

/**
 * Captures a small, contiguous raw-source window around a selection.
 *
 * The line and character limits apply only to context. The selected source stays intact even when
 * it exceeds those limits.
 */
export function sourceExcerptForRegion(
	source: string | LineData,
	region: SourceRegion,
	sourceLanguage?: string,
	{
		maxLines = SOURCE_EXCERPT_MAX_LINES,
		maxChars = SOURCE_EXCERPT_MAX_CHARS
	}: { maxLines?: number; maxChars?: number } = {}
): SourceExcerpt | null {
	const sourceLines = linesFrom(source);
	const parsedRegion = v.safeParse(sourceRegionSchema, region);
	if (!parsedRegion.success) return null;
	const validRegion = parsedRegion.output;
	const sourceLastLine = sourceLines.firstLine + sourceLines.lines.length - 1;
	const endLine = validRegion.endLine ?? validRegion.startLine;
	if (
		!Number.isSafeInteger(validRegion.startLine) ||
		!Number.isSafeInteger(endLine) ||
		validRegion.startLine < sourceLines.firstLine ||
		endLine < validRegion.startLine ||
		endLine > sourceLastLine
	) {
		return null;
	}

	let from = validRegion.startLine - sourceLines.firstLine;
	let to = endLine - sourceLines.firstLine;
	const lineLimit = Math.max(1, Math.floor(maxLines));
	const charLimit = Math.max(0, Math.floor(maxChars));
	let beforeBlocked = false;
	let afterBlocked = false;
	let takeBefore = true;

	while (to - from + 1 < lineLimit && (!beforeBlocked || !afterBlocked)) {
		const direction = takeBefore ? 'before' : 'after';
		takeBefore = !takeBefore;
		if (direction === 'before') {
			if (beforeBlocked) continue;
			if (from === 0) {
				beforeBlocked = true;
				continue;
			}
			if (excerptLength(sourceLines.lines, from - 1, to) > charLimit) {
				beforeBlocked = true;
				continue;
			}
			from -= 1;
		} else {
			if (afterBlocked) continue;
			if (to === sourceLines.lines.length - 1) {
				afterBlocked = true;
				continue;
			}
			if (excerptLength(sourceLines.lines, from, to + 1) > charLimit) {
				afterBlocked = true;
				continue;
			}
			to += 1;
		}
	}

	const text = sourceLines.lines.slice(from, to + 1).join('\n');
	if (
		text.length === 0 ||
		text.length > SOURCE_EXCERPT_LIMITS.characters ||
		to - from + 1 > SOURCE_EXCERPT_LIMITS.lines
	) {
		return null;
	}
	const parsedLanguage = v.safeParse(sourceLanguageSchema, sourceLanguage?.trim() ?? '');
	const candidate = {
		firstLine: sourceLines.firstLine + from,
		text,
		...(parsedLanguage.success ? { sourceLanguage: parsedLanguage.output } : {}),
		...(from > 0 ? { truncatedBefore: true } : {}),
		...(to < sourceLines.lines.length - 1 ? { truncatedAfter: true } : {})
	};
	const parsedExcerpt = v.safeParse(sourceExcerptSchema, candidate);
	return parsedExcerpt.success && sourceExcerptContainsRegion(parsedExcerpt.output, validRegion)
		? parsedExcerpt.output
		: null;
}

/**
 * Uses the filename extension as a Shiki language hint.
 * Shiki accepts common extensions as aliases and falls back to text.
 */
export function sourceLanguageForFilename(filename: string): string | undefined {
	const basename = filename.replaceAll('\\', '/').split('/').at(-1)?.trim().toLowerCase();
	if (!basename) return undefined;
	const extension = basename.includes('.') ? basename.split('.').at(-1) : basename;
	if (!extension) return undefined;
	const parsed = v.safeParse(sourceLanguageSchema, extension);
	return parsed.success ? parsed.output : undefined;
}
