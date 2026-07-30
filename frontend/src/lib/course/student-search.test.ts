import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import {
	MAX_STUDENT_SEARCH_PAGE_SIZE,
	MAX_STUDENT_SEARCH_QUERY_CHARS,
	MAX_STUDENT_SEARCH_TAGS,
	studentSearchLimitSchema,
	studentSearchQuerySchema,
	studentSearchTagSchema,
	studentSearchTagsSchema
} from './student-search';

const routeSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/courses/CourseRoutes.kt', import.meta.url),
	'utf8'
);
const configurationSource = readFileSync(
	new URL(
		'../../../../backend/src/main/kotlin/courses/CourseConfigurationValidator.kt',
		import.meta.url
	),
	'utf8'
);

describe('student search boundaries', () => {
	it('keeps frontend page query and tag limits aligned with the backend', () => {
		expect(MAX_STUDENT_SEARCH_PAGE_SIZE).toBe(
			kotlinLimit(routeSource, 'MAX_STUDENT_SEARCH_PAGE_SIZE')
		);
		expect(MAX_STUDENT_SEARCH_QUERY_CHARS).toBe(
			kotlinLimit(routeSource, 'MAX_STUDENT_SEARCH_QUERY_CHARS')
		);
		expect(MAX_STUDENT_SEARCH_TAGS).toBe(kotlinLimit(configurationSource, 'MAX_TAGS'));
	});

	it('accepts the exact query boundary and rejects one more character', () => {
		expect(
			v.safeParse(studentSearchQuerySchema, 'q'.repeat(MAX_STUDENT_SEARCH_QUERY_CHARS)).success
		).toBe(true);
		expect(
			v.safeParse(studentSearchQuerySchema, 'q'.repeat(MAX_STUDENT_SEARCH_QUERY_CHARS + 1)).success
		).toBe(false);
	});

	it('requires valid unique tag slugs within the course-wide cardinality limit', () => {
		const tags = Array.from({ length: MAX_STUDENT_SEARCH_TAGS }, (_, index) => `tag-${index}`);

		expect(v.safeParse(studentSearchTagSchema, 'x'.repeat(50)).success).toBe(true);
		expect(v.safeParse(studentSearchTagSchema, 'not_valid').success).toBe(false);
		expect(v.safeParse(studentSearchTagsSchema, tags).success).toBe(true);
		expect(v.safeParse(studentSearchTagsSchema, [...tags, 'overflow']).success).toBe(false);
		expect(v.safeParse(studentSearchTagsSchema, ['same', 'same']).success).toBe(false);
	});

	it('keeps the overall show-all request bounded to one thousand students', () => {
		expect(v.safeParse(studentSearchLimitSchema, 1000).success).toBe(true);
		expect(v.safeParse(studentSearchLimitSchema, 1001).success).toBe(false);
	});
});

function kotlinLimit(source: string, name: string): number {
	const match = source.match(new RegExp(`const val ${name} = ([0-9][0-9_]*)`));
	if (!match) throw new Error(`Missing backend student search limit ${name}`);
	return Number(match[1].replaceAll('_', ''));
}
