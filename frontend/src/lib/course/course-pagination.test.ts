import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import { courseCursorSchema, COURSE_PAGE_LIMIT, COURSE_PAGE_MAX_LIMIT } from './course-pagination';

const backendPaginationSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/courses/CourseSettingsService.kt', import.meta.url),
	'utf8'
);

function backendLimit(name: string): number {
	const match = backendPaginationSource.match(
		new RegExp(`(?:internal )?const val ${name} = ([0-9][0-9_]*)`)
	);
	if (!match) throw new Error(`Missing backend course limit ${name}`);
	return Number(match[1].replaceAll('_', ''));
}

describe('course pagination', () => {
	it('pins frontend page limits to the backend contract', () => {
		expect(COURSE_PAGE_LIMIT).toBe(backendLimit('DEFAULT_COURSE_PAGE_SIZE'));
		expect(COURSE_PAGE_MAX_LIMIT).toBe(backendLimit('MAX_COURSE_PAGE_SIZE'));
	});

	it('accepts the largest emitted course cursor and rejects non-canonical values', () => {
		expect(v.safeParse(courseCursorSchema, String(Number.MAX_SAFE_INTEGER)).success).toBe(true);
		for (const cursor of ['0', '-1', '01', '1.5', String(Number.MAX_SAFE_INTEGER + 1)]) {
			expect(v.safeParse(courseCursorSchema, cursor).success).toBe(false);
		}
	});
});
