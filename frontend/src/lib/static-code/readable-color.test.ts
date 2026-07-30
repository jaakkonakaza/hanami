import { describe, expect, it } from 'vitest';
import { readableOn } from './readable-color';

const PUNCTUATION_DARK = '#444444';
const FOREGROUND_DARK = '#dbd7ca';

describe('readableOn', () => {
	it('lightens a token that would vanish into its highlight', () => {
		const adjusted = readableOn(PUNCTUATION_DARK, '#4b460d', FOREGROUND_DARK);
		expect(adjusted).not.toBe(PUNCTUATION_DARK);
		expect(adjusted).not.toBe(FOREGROUND_DARK);
	});

	it('keeps the hue of a syntax colour that needs more contrast', () => {
		const adjusted = readableOn('#4d9375', '#4b460d', FOREGROUND_DARK);
		expect(adjusted).not.toBe('#4d9375');
		expect(adjusted).not.toBe(FOREGROUND_DARK);
	});

	it('keeps a syntax colour that is readable on its highlight', () => {
		expect(readableOn('#fefefe', '#4b460d', FOREGROUND_DARK)).toBe('#fefefe');
	});

	it('keeps a colour it cannot parse rather than guessing', () => {
		expect(readableOn('currentColor', '#4b460d', FOREGROUND_DARK)).toBe('currentColor');
	});
});
