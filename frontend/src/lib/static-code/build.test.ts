import { describe, expect, it } from 'vitest';
import type { SourceRegion } from '$lib/annotations/annotations';
import type { LineData } from '$lib/files/highlight-model';
import { staticCodeForRegion } from './build';
import type { StaticCodeBlock } from './model';

function lines(...texts: string[]): LineData {
	return {
		paletteId: 'test',
		palette: [
			{
				colorDark: '#e6edf3',
				colorLight: '#1f2328',
				colorGithubLight: undefined,
				colorGithubDark: undefined,
				colorCatppuccinLatte: undefined,
				colorCatppuccinMocha: undefined
			}
		],
		lines: texts.map((text, index) => ({
			line: index + 1,
			isTemplate: false,
			tokens: [{ text, style: 0 }]
		}))
	};
}

const region = (
	startLine: number,
	startColumn: number,
	endLine: number,
	endColumn: number
): SourceRegion => ({ startLine, startColumn, endLine, endColumn });

const text = (code: StaticCodeBlock) =>
	code.lines.map((line) => line.tokens.map((token) => token.text).join('')).join('\n');

const highlighted = (code: StaticCodeBlock) =>
	code.lines
		.flatMap((line) => line.tokens)
		.filter((token) => token.highlighted)
		.map((token) => token.text)
		.join('');

describe('staticCodeForRegion', () => {
	const code = lines('one', 'two', 'three', 'four', 'five', 'six');

	it('includes context with original line numbers', () => {
		const block = staticCodeForRegion(code, region(3, 1, 3, 6), 1);
		expect(text(block)).toBe('two\nthree\nfour');
		expect(block.lines.map((line) => line.line)).toEqual([2, 3, 4]);
	});

	it('clamps at file boundaries', () => {
		expect(text(staticCodeForRegion(code, region(1, 1, 1, 4)))).toBe('one\ntwo\nthree');
		expect(text(staticCodeForRegion(code, region(6, 1, 6, 4)))).toBe('four\nfive\nsix');
	});

	it('splits tokens at region boundaries', () => {
		const block = staticCodeForRegion(lines('abcdef'), region(1, 3, 1, 5), 0);
		expect(block.lines[0].tokens.map((token) => [token.text, token.highlighted])).toEqual([
			['ab', false],
			['cd', true],
			['ef', false]
		]);
	});

	it('highlights whole middle lines and partial boundary lines', () => {
		expect(highlighted(staticCodeForRegion(code, region(2, 2, 4, 3), 0))).toBe('wothreefo');
	});

	it('preserves token theme colors', () => {
		const multi: LineData = {
			paletteId: 'test',
			palette: [
				{
					colorDark: '#cb7676',
					colorLight: '#ab5959',
					colorGithubLight: '#101010',
					colorGithubDark: '#202020',
					colorCatppuccinLatte: '#303030',
					colorCatppuccinMocha: '#404040'
				},
				{
					colorDark: '#80a665',
					colorLight: '#59873a',
					colorGithubLight: '#505050',
					colorGithubDark: '#606060',
					colorCatppuccinLatte: '#707070',
					colorCatppuccinMocha: '#808080'
				}
			],
			lines: [
				{
					line: 1,
					isTemplate: false,
					tokens: [
						{ text: 'def ', style: 0 },
						{ text: 'f():', style: 1 }
					]
				}
			]
		};
		expect(staticCodeForRegion(multi, region(1, 5, 1, 6), 0).lines[0].tokens).toEqual([
			{
				text: 'def ',
				color: '#ab5959',
				colorDark: '#cb7676',
				colorGithubLight: '#101010',
				colorGithubDark: '#202020',
				colorCatppuccinLatte: '#303030',
				colorCatppuccinMocha: '#404040',
				highlighted: false
			},
			{
				text: 'f',
				color: '#59873a',
				colorDark: '#80a665',
				colorGithubLight: '#505050',
				colorGithubDark: '#606060',
				colorCatppuccinLatte: '#707070',
				colorCatppuccinMocha: '#808080',
				highlighted: true
			},
			{
				text: '():',
				color: '#59873a',
				colorDark: '#80a665',
				colorGithubLight: '#505050',
				colorGithubDark: '#606060',
				colorCatppuccinLatte: '#707070',
				colorCatppuccinMocha: '#808080',
				highlighted: false
			}
		]);
	});
});
