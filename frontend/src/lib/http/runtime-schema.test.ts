import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import {
	absoluteHttpUrlSchema,
	httpOriginSchema,
	nonNegativeSafeIntegerSchema,
	positiveSafeIntegerSchema
} from './runtime-schema';

describe('runtime boundary schemas', () => {
	it.each([1, 42, Number.MAX_SAFE_INTEGER])('accepts positive safe integer %s', (value) => {
		expect(v.parse(positiveSafeIntegerSchema, value)).toBe(value);
	});

	it.each([0, -1, 1.5, Number.MAX_SAFE_INTEGER + 1, Number.NaN, Number.POSITIVE_INFINITY])(
		'rejects unsafe integer %s',
		(value) => {
			expect(() => v.parse(positiveSafeIntegerSchema, value)).toThrow();
		}
	);

	it('accepts zero only through the non-negative integer schema', () => {
		expect(v.parse(nonNegativeSafeIntegerSchema, 0)).toBe(0);
		expect(() => v.parse(nonNegativeSafeIntegerSchema, -1)).toThrow();
		expect(() => v.parse(nonNegativeSafeIntegerSchema, Number.MAX_SAFE_INTEGER + 1)).toThrow();
	});

	it.each(['https://plus.example/path', 'http://localhost:8000/api/v2/'])(
		'accepts absolute HTTP URL %s',
		(value) => {
			expect(v.parse(absoluteHttpUrlSchema, value)).toBe(value);
		}
	);

	it.each([
		'/relative',
		'javascript:alert(1)',
		'file:///tmp/data',
		'https://user:secret@plus.example/path'
	])('rejects unsafe URL %s', (value) => {
		expect(() => v.parse(absoluteHttpUrlSchema, value)).toThrow();
	});

	it('distinguishes origins from URLs containing paths, queries, or fragments', () => {
		expect(v.parse(httpOriginSchema, 'https://plus.example')).toBe('https://plus.example');
		for (const value of [
			'https://plus.example/api',
			'https://plus.example/?query=1',
			'https://plus.example/#fragment'
		]) {
			expect(() => v.parse(httpOriginSchema, value)).toThrow();
		}
	});
});
