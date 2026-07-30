import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import { DOCUMENT_TITLE_MAX_CHARS, MAX_DOCUMENT_COMMENT_COUNT } from './document-limits';
import {
	DOCUMENT_CURSOR_MAX_CHARS,
	DOCUMENT_PAGE_LIMIT,
	DOCUMENT_PAGE_MAX_LIMIT,
	staffDocumentPageSchema
} from './document-page';

const backendDocumentSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/feedback/DocumentSummary.kt', import.meta.url),
	'utf8'
);

describe('frontend and backend document limit parity', () => {
	function backendLimit(name: string): number {
		const match = backendDocumentSource.match(new RegExp(`const val ${name} = ([0-9][0-9_]*)`));
		if (!match) throw new Error(`Missing backend document limit ${name}`);
		return Number(match[1].replaceAll('_', ''));
	}

	it('pins document storage and staff-page limits', () => {
		expect(DOCUMENT_TITLE_MAX_CHARS).toBe(backendLimit('MAX_DOCUMENT_TITLE_CHARS'));
		expect(DOCUMENT_PAGE_LIMIT).toBe(backendLimit('DEFAULT_STAFF_DOCUMENT_PAGE_SIZE'));
		expect(DOCUMENT_PAGE_MAX_LIMIT).toBe(backendLimit('MAX_STAFF_DOCUMENT_PAGE_SIZE'));
		expect(DOCUMENT_CURSOR_MAX_CHARS).toBe(backendLimit('MAX_DOCUMENT_CURSOR_CHARS'));
	});

	it('accepts the maximum staff page and cursor, then rejects either overflow', () => {
		const summary = {
			id: 'Document0001',
			studentId: 1,
			student: null,
			title: 'Feedback',
			commentCount: 0,
			sharedWithStudent: false,
			updatedAtMillis: 1
		};
		const items = Array.from({ length: DOCUMENT_PAGE_MAX_LIMIT }, () => summary);
		expect(
			v.safeParse(staffDocumentPageSchema, {
				items,
				nextCursor: 'a'.repeat(DOCUMENT_CURSOR_MAX_CHARS)
			}).success
		).toBe(true);
		expect(
			v.safeParse(staffDocumentPageSchema, {
				items: [...items, summary],
				nextCursor: null
			}).success
		).toBe(false);
		expect(
			v.safeParse(staffDocumentPageSchema, {
				items: [],
				nextCursor: 'a'.repeat(DOCUMENT_CURSOR_MAX_CHARS + 1)
			}).success
		).toBe(false);
		expect(
			v.safeParse(staffDocumentPageSchema, {
				items: [],
				nextCursor: 'cursor='
			}).success
		).toBe(false);
	});

	it('bounds summary titles and comment counts like every sibling field', () => {
		const summary = {
			id: 'Document0001',
			studentId: 1,
			student: null,
			title: 'Feedback',
			commentCount: 0,
			sharedWithStudent: false,
			updatedAtMillis: 1
		};
		const pageWith = (item: typeof summary) =>
			v.safeParse(staffDocumentPageSchema, { items: [item], nextCursor: null }).success;

		expect(pageWith({ ...summary, title: 'x'.repeat(DOCUMENT_TITLE_MAX_CHARS) })).toBe(true);
		expect(pageWith({ ...summary, title: 'x'.repeat(DOCUMENT_TITLE_MAX_CHARS + 1) })).toBe(false);
		expect(pageWith({ ...summary, commentCount: MAX_DOCUMENT_COMMENT_COUNT })).toBe(true);
		expect(pageWith({ ...summary, commentCount: MAX_DOCUMENT_COMMENT_COUNT + 1 })).toBe(false);
	});
});
