import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import {
	boundedPageSchema,
	positiveSafeIntegerCursorSchema,
	urlSafeBase64CursorSchema
} from './pagination-schema';

describe('pagination response schemas', () => {
	const pageSchema = boundedPageSchema(v.string(), 2, urlSafeBase64CursorSchema(4));

	it('accepts a full page and cursor at their exact limits', () => {
		expect(
			v.safeParse(pageSchema, {
				items: ['first', 'second'],
				nextCursor: 'a-_9'
			}).success
		).toBe(true);
	});

	it('rejects oversized pages and malformed or oversized cursors', () => {
		expect(
			v.safeParse(pageSchema, {
				items: ['first', 'second', 'third'],
				nextCursor: null
			}).success
		).toBe(false);
		expect(v.safeParse(pageSchema, { items: [], nextCursor: 'a' }).success).toBe(false);
		expect(v.safeParse(pageSchema, { items: [], nextCursor: 'a===' }).success).toBe(false);
		expect(v.safeParse(pageSchema, { items: [], nextCursor: 'abcde' }).success).toBe(false);
	});

	it('accepts only canonical positive JavaScript-safe integer cursors', () => {
		expect(
			v.safeParse(positiveSafeIntegerCursorSchema, String(Number.MAX_SAFE_INTEGER)).success
		).toBe(true);
		for (const cursor of ['', '0', '-1', '01', '1.5', String(Number.MAX_SAFE_INTEGER + 1)]) {
			expect(v.safeParse(positiveSafeIntegerCursorSchema, cursor).success).toBe(false);
		}
	});
});
