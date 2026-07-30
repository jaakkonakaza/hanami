import { describe, expect, it } from 'vitest';
import type { LineData } from '$lib/files/highlight-model';
import { sourceExcerptForRegion, sourceLanguageForFilename } from './source-excerpt';

describe('sourceExcerptForRegion', () => {
	it('captures balanced context within the default line budget', () => {
		expect(
			sourceExcerptForRegion(
				['one', 'two', 'three', 'four', 'five', 'six', 'seven'].join('\n'),
				{ startLine: 4, startColumn: 2, endLine: 4, endColumn: 4 },
				'python'
			)
		).toEqual({
			firstLine: 2,
			text: ['two', 'three', 'four', 'five', 'six'].join('\n'),
			sourceLanguage: 'python',
			truncatedBefore: true,
			truncatedAfter: true
		});
	});

	it('keeps the full selected range when it exceeds context budgets', () => {
		const selected = ['selected one', 'selected two', 'selected three'];
		expect(
			sourceExcerptForRegion(
				['before', ...selected, 'after'].join('\n'),
				{
					startLine: 2,
					endLine: 4
				},
				undefined,
				{ maxLines: 2, maxChars: 5 }
			)
		).toEqual({
			firstLine: 2,
			text: selected.join('\n'),
			truncatedBefore: true,
			truncatedAfter: true
		});
	});

	it('drops context lines that would shift absolute columns', () => {
		expect(
			sourceExcerptForRegion(['a'.repeat(300), 'selected', 'after'].join('\n'), {
				startLine: 2,
				startColumn: 2,
				endColumn: 5
			})
		).toEqual({
			firstLine: 2,
			text: 'selected\nafter',
			truncatedBefore: true
		});
	});

	it('reconstructs raw text from highlighted line data without keeping its palette', () => {
		const source: LineData = {
			paletteId: 'test',
			palette: [
				{
					colorLight: '#000',
					colorDark: '#fff',
					colorGithubLight: '#111',
					colorGithubDark: '#eee',
					colorCatppuccinLatte: '#222',
					colorCatppuccinMocha: '#ddd'
				}
			],
			lines: [
				{
					line: 1,
					isTemplate: false,
					tokens: [
						{ text: 'const ', style: 0 },
						{ text: 'x', style: 0 }
					]
				},
				{ line: 2, isTemplate: false, tokens: [{ text: '= 1', style: 0 }] }
			]
		};
		expect(sourceExcerptForRegion(source, { startLine: 2 })).toEqual({
			firstLine: 1,
			text: 'const x\n= 1'
		});
	});

	it('returns null when the selected region no longer exists in the source', () => {
		expect(sourceExcerptForRegion('one\ntwo', { startLine: 3 })).toBeNull();
		expect(sourceExcerptForRegion('one\ntwo', { startLine: 2, endLine: 1 })).toBeNull();
		expect(sourceExcerptForRegion('x', { startLine: 1, startColumn: 3 })).toBeNull();
		expect(sourceExcerptForRegion('x', { startLine: 1, startColumn: 1, endColumn: 3 })).toBeNull();
	});

	it('omits invalid optional language hints', () => {
		expect(sourceExcerptForRegion('x', { startLine: 1 }, 'bad language')).toEqual({
			firstLine: 1,
			text: 'x'
		});
	});

	it('omits empty and oversized source snapshots', () => {
		expect(sourceExcerptForRegion('', { startLine: 1 })).toBeNull();
		expect(sourceExcerptForRegion('x'.repeat(100_001), { startLine: 1 })).toBeNull();
		expect(
			sourceExcerptForRegion(Array.from({ length: 10_001 }, () => 'x').join('\n'), {
				startLine: 1,
				endLine: 10_001
			})
		).toBeNull();
	});
});

describe('sourceLanguageForFilename', () => {
	it('uses an extension or extensionless basename as a highlighter hint', () => {
		expect(sourceLanguageForFilename('src/example.PY')).toBe('py');
		expect(sourceLanguageForFilename('Dockerfile')).toBe('dockerfile');
		expect(sourceLanguageForFilename('')).toBeUndefined();
	});

	it('omits filename hints that cannot be persisted safely', () => {
		expect(sourceLanguageForFilename('file.$')).toBeUndefined();
		expect(sourceLanguageForFilename('file.ää')).toBeUndefined();
		expect(sourceLanguageForFilename(`file.${'a'.repeat(65)}`)).toBeUndefined();
	});
});
