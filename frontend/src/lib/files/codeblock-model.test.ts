import { describe, expect, it } from 'vitest';
import { newAnnotation } from '$lib/annotations/annotations';
import { annotationRenderData, inlineCommentLayout } from './codeblock-annotation-geometry';
import { editorHeightsChanged, lineRectsChanged, measuredCodeLayout } from './codeblock-layout';
import { codeLines, syntaxPaletteCss, templateRanges } from './codeblock-model';
import { normalizeSelectionEnd } from './codeblock-selection';
import type { LineData } from './highlight-model';

const source = (values: Array<{ text: string; template?: boolean }>): LineData => ({
	paletteId: 'test',
	palette: [],
	lines: values.map(({ text, template = false }, index) => ({
		line: index + 1,
		isTemplate: template,
		tokens: [{ text, style: 0 }]
	}))
});

describe('code line projection', () => {
	it('preserves raw tabs so source columns stay aligned', () => {
		const lines = codeLines(source([{ text: '\treturn value' }]));

		expect(lines[0].tokens[0].text).toBe('\treturn value');
		expect(lines[0].length).toBe(13);
	});

	it('groups adjacent non-empty template lines', () => {
		const lines = codeLines(
			source([
				{ text: 'first', template: true },
				{ text: '  ', template: true },
				{ text: 'student' },
				{ text: '   ', template: true },
				{ text: 'last', template: true }
			])
		);

		expect(templateRanges(lines)).toEqual([
			{ startIdx: 0, endIdx: 1, firstContentIdx: 0, lastContentIdx: 0 },
			{ startIdx: 3, endIdx: 4, firstContentIdx: 4, lastContentIdx: 4 }
		]);
		expect(templateRanges(codeLines(source([{ text: ' ', template: true }])))).toEqual([]);
	});

	it('uses the first and last non-empty template lines as collapsed boundaries', () => {
		const lines = codeLines(
			source([
				{ text: '', template: true },
				{ text: 'first content', template: true },
				{ text: 'middle content', template: true },
				{ text: 'last content', template: true },
				{ text: '   ', template: true }
			])
		);

		expect(templateRanges(lines)).toEqual([
			{ startIdx: 0, endIdx: 4, firstContentIdx: 1, lastContentIdx: 3 }
		]);
	});

	it('uses light and dark fallbacks for incomplete syntax palettes', () => {
		expect(
			syntaxPaletteCss('code-palette-test', [
				{
					colorLight: '#111',
					colorDark: '#eee',
					colorGithubLight: undefined,
					colorGithubDark: undefined,
					colorCatppuccinLatte: undefined,
					colorCatppuccinMocha: undefined
				}
			])
		).toContain('--color-github-light:#111;--color-github-dark:#eee');
	});
});

describe('annotation geometry', () => {
	it('detects lines that disappear from measured layout', () => {
		expect(lineRectsChanged([{ top: 0, bottom: 17, height: 17 }], [undefined])).toBe(true);
	});

	it('preserves hidden line indexes in measured layout', () => {
		const lineElements: Array<Pick<HTMLElement, 'getBoundingClientRect'> | undefined> = [];
		lineElements[2] = { getBoundingClientRect: () => ({ top: 20 }) as DOMRect };
		const container = { querySelectorAll: <T extends Element>() => [] as T[] };
		const metrics = { originTop: 0, lineHeight: 17 };

		expect(measuredCodeLayout(container, lineElements, metrics).lineRects).toEqual([
			undefined,
			undefined,
			{ top: 20, bottom: 37, height: 17 }
		]);
	});

	it('clamps stale annotation lines and stacks comment editors by ending line', () => {
		const data = source([{ text: 'one' }, { text: 'two' }]);
		const annotations = [
			newAnnotation(
				{ startLine: 20, startColumn: 1, endLine: 21, endColumn: 2 },
				{ id: 'LateNote0001' }
			),
			newAnnotation(
				{ startLine: 2, startColumn: 1, endLine: 2, endColumn: 2 },
				{ id: 'SameLine0001' }
			)
		];
		const rendered = annotationRenderData(annotations, data, codeLines(data));

		expect(rendered.map(({ startLine, endLine }) => ({ startLine, endLine }))).toEqual([
			{ startLine: 2, endLine: 2 },
			{ startLine: 2, endLine: 2 }
		]);
		expect(inlineCommentLayout(rendered, { LateNote0001: 40, SameLine0001: 30 })).toEqual({
			offsetsById: { LateNote0001: 0, SameLine0001: 40 },
			heightsByLine: { 2: 70 }
		});
	});
});

describe('selection and measurement comparisons', () => {
	it('snaps a newline-only end back to the previous line', () => {
		expect(normalizeSelectionEnd(1, 2, 1, [12, 8])).toEqual({
			endLine: 1,
			endColumn: 13
		});
		expect(normalizeSelectionEnd(1, 2, 4, [12, 8])).toEqual({
			endLine: 2,
			endColumn: 4
		});
	});

	it('ignores equivalent layout measurements', () => {
		const rects = [{ top: 1, bottom: 4, height: 3 }];
		expect(lineRectsChanged(rects, [{ ...rects[0] }])).toBe(false);
		expect(lineRectsChanged(rects, [{ top: 2, bottom: 5, height: 3 }])).toBe(true);
		expect(editorHeightsChanged({ a: 20 }, { a: 20 })).toBe(false);
		expect(editorHeightsChanged({ a: 20 }, { a: 21 })).toBe(true);
	});
});
