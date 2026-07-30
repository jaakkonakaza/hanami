import { describe, expect, it } from 'vitest';
import { parseOptionalInteger, parseOptionalPoints, roundOptionalNumber } from './number';

describe('number utilities', () => {
	it('parses optional integer fields', () => {
		expect(parseOptionalInteger('')).toBeNull();
		expect(parseOptionalInteger('not a number')).toBeNull();
		expect(parseOptionalInteger('4.6')).toBe(5);
	});

	it('clamps points fields into the accepted range', () => {
		expect(parseOptionalPoints('', 20)).toBeNull();
		expect(parseOptionalPoints('200', 20)).toBe(20);
		expect(parseOptionalPoints('-5', 20)).toBe(0);
		expect(parseOptionalPoints('12.6', 20)).toBe(13);
	});

	it('rounds optional numbers', () => {
		expect(roundOptionalNumber(null)).toBeNull();
		expect(roundOptionalNumber(undefined)).toBeNull();
		expect(roundOptionalNumber(4.4)).toBe(4);
	});
});
