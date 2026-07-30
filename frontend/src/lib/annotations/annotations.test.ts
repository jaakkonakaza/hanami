import { describe, expect, it } from 'vitest';
import type { LineData } from '$lib/files/highlight-model';
import {
	annotationId,
	categoryId,
	contentHtml,
	contentMarkdown,
	endColumn,
	endLine,
	isEmptyAnnotation,
	isStaffOnly,
	newAnnotation,
	phraseId,
	setCategoryId,
	setContentFromHtml,
	setContentFromMarkdown,
	setStaffOnly,
	setTone,
	startColumn,
	startLine,
	tone
} from './annotations';

const make = (over: Parameters<typeof newAnnotation>[1] = {}) =>
	newAnnotation(
		{ startLine: 2, startColumn: 3, endLine: 2, endColumn: 8 },
		{ id: 'Annotate0001', ...over }
	);

describe('newAnnotation', () => {
	it('creates the native annotation model without file or SARIF state', () => {
		const annotation = make();
		expect(annotation).toEqual({
			id: 'Annotate0001',
			region: { startLine: 2, startColumn: 3, endLine: 2, endColumn: 8 },
			markdown: '',
			tone: 'note',
			staffOnly: false
		});
		expect(annotationId(annotation)).toBe('Annotate0001');
		expect(annotation).not.toHaveProperty('ruleId');
		expect(annotation).not.toHaveProperty('locations');
		expect(annotation).not.toHaveProperty('properties');
	});

	it('applies content and optional domain metadata', () => {
		const annotation = make({
			contentHtml: '<p>Nice</p>',
			staffOnly: true,
			categoryId: 'Category0001',
			phraseId: 'Phrase000001',
			tone: 'info',
			authorUserId: 42
		});
		expect(annotation).toMatchObject({
			markdown: 'Nice',
			staffOnly: true,
			categoryId: 'Category0001',
			phraseId: 'Phrase000001',
			tone: 'info',
			authorUserId: 42
		});
	});

	it('rejects non-Hanami identities', () => {
		expect(() => make({ id: 'short' })).toThrow();
	});
});

describe('region accessors', () => {
	it('applies defaults for absent bounds', () => {
		const annotation = newAnnotation({ startLine: 4 });
		expect(startLine(annotation)).toBe(4);
		expect(endLine(annotation)).toBe(4);
		expect(startColumn(annotation)).toBe(1);
	});

	it('resolves an absent endColumn against loaded code', () => {
		const lines: LineData = {
			paletteId: 'test',
			palette: [],
			lines: [
				{ line: 1, isTemplate: false, tokens: [{ text: 'abc', style: 0 }] },
				{
					line: 2,
					isTemplate: false,
					tokens: [
						{ text: 'de', style: 0 },
						{ text: 'fgh', style: 0 }
					]
				}
			]
		};
		const annotation = newAnnotation({ startLine: 2 });
		expect(endColumn(annotation, lines)).toBe(6);
		expect(endColumn(annotation)).toBe(Number.MAX_SAFE_INTEGER);
		const pinnedEnd = newAnnotation({ startLine: 2, endColumn: 4 });
		expect(endColumn(pinnedEnd, lines)).toBe(4);
	});
});

describe('content', () => {
	it('stores Markdown as the canonical content', () => {
		const annotation = make();
		setContentFromHtml(annotation, '<p>Use an <strong>f-string</strong></p>');
		expect(contentMarkdown(annotation)).toBe('Use an **f-string**');
		expect(annotation).not.toHaveProperty('message');
	});

	it('returns exact editor HTML after an edit and rerenders imported Markdown', () => {
		const annotation = make();
		const html = '<p>Keep <u>this</u> underline</p>';
		setContentFromHtml(annotation, html);
		expect(contentHtml(annotation)).toBe(html);
		setContentFromMarkdown(annotation, 'second');
		expect(contentHtml(annotation)).toContain('second');
	});

	it('recognizes empty editor placeholders', () => {
		const annotation = make();
		expect(isEmptyAnnotation(annotation)).toBe(true);
		setContentFromHtml(annotation, '<p></p>');
		expect(isEmptyAnnotation(annotation)).toBe(true);
		setContentFromHtml(annotation, '<p>x</p>');
		expect(isEmptyAnnotation(annotation)).toBe(false);
	});
});

describe('typed metadata', () => {
	it('updates fields without a property bag', () => {
		const annotation = make();
		setStaffOnly(annotation, true);
		setCategoryId(annotation, 'Category0009');
		setTone(annotation, 'good');
		expect(isStaffOnly(annotation)).toBe(true);
		expect(categoryId(annotation)).toBe('Category0009');
		expect(phraseId(annotation)).toBeNull();
		expect(tone(annotation)).toBe('good');
		setCategoryId(annotation, null);
		expect(annotation).not.toHaveProperty('categoryId');
	});
});
