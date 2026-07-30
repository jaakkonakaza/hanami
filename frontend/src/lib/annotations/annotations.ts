import * as v from 'valibot';
import type { LineData } from '$lib/files/highlight-model';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { generatedId, generatedIdSchema } from '$lib/utils/generated-id';
import { htmlToMarkdown, markdownToHtml } from '$lib/utils/markdown';
import type { AnnotationTone } from '$lib/annotations/models';
import { isAnnotationTone } from '$lib/annotations/tone';
import {
	sanitizeEditorHtml,
	trustedEditorOutputHtml,
	type SanitizedHtml
} from '$lib/html/sanitized-html';

const MAX_SOURCE_POSITION = 2_147_483_647;
export const SOURCE_EXCERPT_LIMITS = {
	characters: 100_000,
	lines: 10_000
} as const;

export const sourcePositionSchema = v.pipe(
	positiveSafeIntegerSchema,
	v.maxValue(MAX_SOURCE_POSITION)
);

export const sourceRegionSchema = v.pipe(
	v.strictObject({
		startLine: sourcePositionSchema,
		startColumn: v.optional(sourcePositionSchema),
		endLine: v.optional(sourcePositionSchema),
		endColumn: v.optional(sourcePositionSchema)
	}),
	v.check(
		(region) => (region.endLine ?? region.startLine) >= region.startLine,
		'endLine must not precede startLine'
	),
	v.check((region) => {
		const endLine = region.endLine ?? region.startLine;
		return (
			endLine !== region.startLine ||
			region.endColumn === undefined ||
			region.endColumn > (region.startColumn ?? 1)
		);
	}, 'endColumn must follow startColumn on a single-line region')
);

export const sourceLanguageSchema = v.pipe(
	v.string(),
	v.maxLength(64),
	v.regex(/^[A-Za-z0-9][A-Za-z0-9_+.#-]*$/)
);

export const sourceExcerptSchema = v.strictObject({
	firstLine: sourcePositionSchema,
	text: v.pipe(
		v.string(),
		v.minLength(1),
		v.maxLength(SOURCE_EXCERPT_LIMITS.characters),
		v.check(
			(text) => text.split('\n').length <= SOURCE_EXCERPT_LIMITS.lines,
			'Source excerpt has too many lines'
		)
	),
	sourceLanguage: v.optional(sourceLanguageSchema),
	truncatedBefore: v.optional(v.boolean()),
	truncatedAfter: v.optional(v.boolean())
});

const annotationToneSchema = v.picklist(['good', 'note', 'improve', 'info']);

export const annotationSchema = v.strictObject({
	id: generatedIdSchema,
	region: sourceRegionSchema,
	markdown: v.string(),
	tone: annotationToneSchema,
	staffOnly: v.boolean(),
	categoryId: v.optional(generatedIdSchema),
	phraseId: v.optional(generatedIdSchema),
	authorUserId: v.optional(positiveSafeIntegerSchema)
});

export type SourceRegion = v.InferOutput<typeof sourceRegionSchema>;
export type SourceExcerpt = v.InferOutput<typeof sourceExcerptSchema>;
export type Annotation = v.InferOutput<typeof annotationSchema>;

export function sourceExcerptContainsRegion(excerpt: SourceExcerpt, region: SourceRegion): boolean {
	const lines = excerpt.text.split('\n');
	const endLine = region.endLine ?? region.startLine;
	const startIndex = region.startLine - excerpt.firstLine;
	const endIndex = endLine - excerpt.firstLine;
	if (startIndex < 0 || endIndex < startIndex || endIndex >= lines.length) return false;
	if ((region.startColumn ?? 1) > lines[startIndex].length + 1) return false;
	if (region.endColumn !== undefined && region.endColumn > lines[endIndex].length + 1) return false;
	return true;
}

export type AnnotationDefaults = {
	staffOnly?: boolean;
	categoryId?: string | null;
	phraseId?: string | null;
	tone?: AnnotationTone;
	authorUserId?: number | null;
};

export function newAnnotation(
	region: SourceRegion,
	opts: AnnotationDefaults & { id?: string; contentHtml?: string } = {}
): Annotation {
	const annotation: Annotation = {
		id: opts.id === undefined ? generatedId() : v.parse(generatedIdSchema, opts.id),
		region: { ...region },
		markdown: '',
		tone: opts.tone ?? 'note',
		staffOnly: opts.staffOnly ?? false
	};
	if (opts.categoryId != null) annotation.categoryId = v.parse(generatedIdSchema, opts.categoryId);
	if (opts.phraseId != null) annotation.phraseId = v.parse(generatedIdSchema, opts.phraseId);
	if (opts.authorUserId != null) annotation.authorUserId = opts.authorUserId;
	if (opts.contentHtml) setContentFromHtml(annotation, opts.contentHtml);
	return annotation;
}

export function annotationId(annotation: Annotation): string {
	return annotation.id;
}

export function regionOf(annotation: Annotation): SourceRegion {
	return annotation.region;
}

export function setRegion(annotation: Annotation, region: SourceRegion): void {
	annotation.region = { ...region };
}

/** 1-based. */
export function startLine(annotation: Annotation): number {
	return annotation.region.startLine;
}

/** 1-based; defaults to startLine. */
export function endLine(annotation: Annotation): number {
	return annotation.region.endLine ?? annotation.region.startLine;
}

/** 1-based; defaults to 1. */
export function startColumn(annotation: Annotation): number {
	return annotation.region.startColumn ?? 1;
}

/** One-based and exclusive. An absent endColumn means end-of-line. */
export function endColumn(annotation: Annotation, lines?: LineData): number {
	if (annotation.region.endColumn != null) return annotation.region.endColumn;
	const tokens = lines?.lines[endLine(annotation) - 1]?.tokens;
	if (!tokens) return Number.MAX_SAFE_INTEGER;
	return tokens.reduce((length, token) => length + token.text.length, 0) + 1;
}

export function compareAnnotationPosition(left: Annotation, right: Annotation): number {
	return (
		startLine(left) - startLine(right) ||
		startColumn(left) - startColumn(right) ||
		endLine(left) - endLine(right) ||
		endColumn(left) - endColumn(right)
	);
}

const htmlMemo = new WeakMap<Annotation, { markdown: string; html: SanitizedHtml }>();

export function contentMarkdown(annotation: Annotation): string {
	return annotation.markdown;
}

export function contentHtml(annotation: Annotation): SanitizedHtml {
	const markdown = annotation.markdown;
	const memoized = htmlMemo.get(annotation);
	if (memoized && memoized.markdown === markdown) return memoized.html;
	if (markdown === '') return sanitizeEditorHtml('');
	const html = sanitizeEditorHtml(markdownToHtml(markdown));
	htmlMemo.set(annotation, { markdown, html });
	return html;
}

export function setContentFromHtml(annotation: Annotation, html: string): void {
	const markdown = isEmptyHtml(html) ? '' : htmlToMarkdown(html);
	annotation.markdown = markdown;
	htmlMemo.set(annotation, { markdown, html: trustedEditorOutputHtml(html) });
}

export function setContentFromMarkdown(annotation: Annotation, markdown: string): void {
	annotation.markdown = markdown;
}

/** True when the TipTap HTML has no text content (for example '' or '<p></p>'). */
export function isEmptyHtml(html: string): boolean {
	if (/\bdata-hanami-math=(['"])(?:inline|block)\1/i.test(html)) return false;
	return (
		html
			.replace(/<[^>]*>/g, ' ')
			.replace(/&nbsp;/gi, ' ')
			.trim() === ''
	);
}

export function isEmptyAnnotation(annotation: Annotation): boolean {
	return annotation.markdown.trim() === '';
}

export function isStaffOnly(annotation: Annotation): boolean {
	return annotation.staffOnly;
}

export function setStaffOnly(annotation: Annotation, value: boolean): void {
	annotation.staffOnly = value;
}

export function categoryId(annotation: Annotation): string | null {
	return annotation.categoryId ?? null;
}

export function setCategoryId(annotation: Annotation, id: string | null): void {
	if (id == null) delete annotation.categoryId;
	else annotation.categoryId = v.parse(generatedIdSchema, id);
}

export function phraseId(annotation: Annotation): string | null {
	return annotation.phraseId ?? null;
}

export function setPhraseId(annotation: Annotation, id: string | null): void {
	if (id == null) delete annotation.phraseId;
	else annotation.phraseId = v.parse(generatedIdSchema, id);
}

export function tone(annotation: Annotation): AnnotationTone {
	return isAnnotationTone(annotation.tone) ? annotation.tone : 'note';
}

export function setTone(annotation: Annotation, value: AnnotationTone): void {
	annotation.tone = value;
}
