import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import {
	appendUniquePage,
	gradingCursorSchema,
	GRADING_CURSOR_MAX_CHARS,
	GRADING_PAGE_LIMIT,
	GRADING_PAGE_MAX_LIMIT,
	READY_ASSESSMENT_PAGE_LIMIT
} from './grading-pagination';

const backendPaginationSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/grading/GradingPagination.kt', import.meta.url),
	'utf8'
);
const backendAssessmentPageSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/grading/AssessmentPages.kt', import.meta.url),
	'utf8'
);

function backendLimit(name: string, source = backendPaginationSource): number {
	const match = source.match(new RegExp(`const val ${name} = ([0-9][0-9_]*)`));
	if (!match) throw new Error(`Missing backend grading limit ${name}`);
	return Number(match[1].replaceAll('_', ''));
}

describe('grading pagination', () => {
	it('pins the frontend request limits to the backend contract', () => {
		expect(GRADING_PAGE_LIMIT).toBe(backendLimit('DEFAULT_GRADING_PAGE_SIZE'));
		expect(GRADING_PAGE_MAX_LIMIT).toBe(backendLimit('MAX_GRADING_PAGE_SIZE'));
		expect(GRADING_CURSOR_MAX_CHARS).toBe(backendLimit('MAX_GRADING_CURSOR_CHARS'));
		expect(READY_ASSESSMENT_PAGE_LIMIT).toBe(
			backendLimit('READY_ASSESSMENT_PAGE_SIZE', backendAssessmentPageSource)
		);
	});

	it('accepts a URL-safe cursor at the maximum length and rejects malformed cursors', () => {
		expect(v.safeParse(gradingCursorSchema, 'a'.repeat(GRADING_CURSOR_MAX_CHARS)).success).toBe(
			true
		);
		expect(v.safeParse(gradingCursorSchema, 'a'.repeat(GRADING_CURSOR_MAX_CHARS + 1)).success).toBe(
			false
		);
		expect(v.safeParse(gradingCursorSchema, 'cursor=').success).toBe(false);
	});

	it('appends pages without duplicating rows at a changing page boundary', () => {
		expect(
			appendUniquePage(
				[
					{ id: 1, value: 'old' },
					{ id: 2, value: 'old' }
				],
				[
					{ id: 2, value: 'new' },
					{ id: 3, value: 'new' }
				],
				(item) => item.id
			)
		).toEqual([
			{ id: 1, value: 'old' },
			{ id: 2, value: 'new' },
			{ id: 3, value: 'new' }
		]);
	});
});
