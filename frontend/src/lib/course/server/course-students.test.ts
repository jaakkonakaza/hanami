import { describe, expect, it } from 'vitest';
import {
	getCourseStudentPoints,
	getCourseUserTags,
	searchCourseStudents
} from './course-students.server';
import { testFetchContext } from '$lib/server/test-fixtures';
import { MAX_STUDENT_SEARCH_LIMIT, MAX_STUDENT_SEARCH_PAGE_SIZE } from '$lib/course/student-search';
import { STUDENT_ROSTER_LIMITS } from '$lib/course/student-roster-limits';
import { COURSE_STRUCTURE_LIMITS } from '$lib/course/course-structure-limits';

describe('course student response boundary', () => {
	it('serializes all tag filters as repeated query parameters', async () => {
		let requestedUrl = '';
		await searchCourseStudents(
			testFetchContext(async (input) => {
				requestedUrl = String(input);
				return Response.json({
					students: [],
					total: 0,
					nextCursor: null,
					fetchedAtMillis: 1,
					freshness: 'fresh',
					refreshing: false
				});
			}, 'session-id'),
			42,
			{ q: '', tags: ['group-a', 'fi'], limit: 50 }
		);

		const url = new URL(requestedUrl);
		expect(url.searchParams.getAll('tag')).toEqual(['group-a', 'fi']);
		expect(url.searchParams.get('limit')).toBe('50');
	});

	it.each([
		{ total: Number.MAX_SAFE_INTEGER + 1, fetchedAtMillis: 1 },
		{ total: STUDENT_ROSTER_LIMITS.students + 1, fetchedAtMillis: 1 },
		{ total: 0, fetchedAtMillis: Number.MAX_SAFE_INTEGER + 1 }
	])('rejects unsafe result counts and timestamps', async (invalid) => {
		await expect(
			searchCourseStudents(
				testFetchContext(
					async () =>
						Response.json({
							students: [],
							nextCursor: null,
							freshness: 'fresh',
							refreshing: false,
							...invalid
						}),
					'session-id'
				),
				42,
				{ q: '', limit: 50 }
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});

	it('follows stable cursor pages up to the requested overall limit', async () => {
		const requestedUrls: URL[] = [];
		const requestedLimit = MAX_STUDENT_SEARCH_PAGE_SIZE * 2 + 25;
		const result = await searchCourseStudents(
			testFetchContext(async (input) => {
				const url = new URL(String(input));
				requestedUrls.push(url);
				const after = Number(url.searchParams.get('cursor') ?? 0);
				const limit = Number(url.searchParams.get('limit'));
				const students = Array.from({ length: limit }, (_, index) => student(after + index + 1));
				return Response.json({
					students,
					total: 500,
					nextCursor: String(students.at(-1)?.id),
					fetchedAtMillis: 10,
					freshness: requestedUrls.length === 2 ? 'stale' : 'fresh',
					refreshing: requestedUrls.length === 3
				});
			}, 'session-id'),
			42,
			{ q: 'student', tags: ['group-a'], limit: requestedLimit }
		);

		expect(result.students).toHaveLength(requestedLimit);
		expect(result.students[0]?.id).toBe(1);
		expect(result.students.at(-1)?.id).toBe(requestedLimit);
		expect(result).toMatchObject({
			total: 500,
			fetchedAtMillis: 10,
			freshness: 'stale',
			refreshing: true
		});
		expect(
			requestedUrls.map((url) => ({
				cursor: url.searchParams.get('cursor'),
				limit: url.searchParams.get('limit'),
				tags: url.searchParams.getAll('tag')
			}))
		).toEqual([
			{ cursor: null, limit: '50', tags: ['group-a'] },
			{ cursor: '50', limit: '50', tags: ['group-a'] },
			{ cursor: '100', limit: '25', tags: ['group-a'] }
		]);
	});

	it('rejects a later page that makes the accumulated roster exceed its declared total', async () => {
		let page = 0;
		await expect(
			searchCourseStudents(
				testFetchContext(async () => {
					page += 1;
					if (page === 1) {
						const students = Array.from({ length: MAX_STUDENT_SEARCH_PAGE_SIZE }, (_, index) =>
							student(index + 1)
						);
						return Response.json({
							students,
							total: MAX_STUDENT_SEARCH_PAGE_SIZE,
							nextCursor: String(students.at(-1)?.id),
							fetchedAtMillis: 1,
							freshness: 'fresh',
							refreshing: false
						});
					}
					return Response.json({
						students: [student(MAX_STUDENT_SEARCH_PAGE_SIZE + 1)],
						total: MAX_STUDENT_SEARCH_PAGE_SIZE,
						nextCursor: null,
						fetchedAtMillis: 1,
						freshness: 'fresh',
						refreshing: false
					});
				}, 'session-id'),
				42,
				{ q: '', limit: MAX_STUDENT_SEARCH_PAGE_SIZE + 1 }
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
		expect(page).toBe(2);
	});

	it.each([
		{
			name: 'out-of-order students',
			body: {
				students: [student(2), student(1)],
				total: 2,
				nextCursor: null,
				fetchedAtMillis: 1,
				freshness: 'fresh',
				refreshing: false
			}
		},
		{
			name: 'cursor not matching the last student',
			body: {
				students: Array.from({ length: MAX_STUDENT_SEARCH_PAGE_SIZE }, (_, index) =>
					student(index + 1)
				),
				total: 100,
				nextCursor: '49',
				fetchedAtMillis: 1,
				freshness: 'fresh',
				refreshing: false
			}
		},
		{
			name: 'cursor on a partial page',
			body: {
				students: [student(1)],
				total: 2,
				nextCursor: '1',
				fetchedAtMillis: 1,
				freshness: 'fresh',
				refreshing: false
			}
		}
	])('rejects $name', async ({ body }) => {
		await expect(
			searchCourseStudents(
				testFetchContext(async () => Response.json(body), 'session-id'),
				42,
				{ q: '', limit: MAX_STUDENT_SEARCH_PAGE_SIZE }
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});

	it('rejects an overall limit outside the supported show-all boundary', async () => {
		await expect(
			searchCourseStudents(
				testFetchContext(async () => {
					throw new Error('must not fetch');
				}, 'session-id'),
				42,
				{ q: '', limit: MAX_STUDENT_SEARCH_LIMIT + 1 }
			)
		).rejects.toBeInstanceOf(RangeError);
	});

	it.each([
		{ username: 'bad\u0000name' },
		{ participantPageUrl: 'https://plus.example/participant/1#fragment' },
		{ tagSlugs: undefined },
		{ participantPageUrl: undefined }
	])('rejects invalid bounded student metadata %j', async (override) => {
		await expect(
			searchCourseStudents(
				testFetchContext(
					async () =>
						Response.json({
							students: [{ ...student(1), ...override }],
							total: 1,
							nextCursor: null,
							fetchedAtMillis: 1,
							freshness: 'fresh',
							refreshing: false
						}),
					'session-id'
				),
				42,
				{ q: '', limit: 50 }
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});
});

describe('course student aggregate response boundaries', () => {
	it('accepts bonus points while requiring sorted unique bounded difficulties', async () => {
		await expect(
			getCourseStudentPoints(
				testFetchContext(
					async () =>
						Response.json({
							points: 12,
							maxPoints: 10,
							difficulties: [
								{ difficulty: 'easy', points: 7, maxPoints: 5 },
								{ difficulty: 'hard', points: 5, maxPoints: 5 }
							]
						}),
					'session-id'
				),
				42,
				7
			)
		).resolves.toMatchObject({ points: 12, maxPoints: 10 });
	});

	it('rejects unordered, duplicate, and oversized difficulty lists', async () => {
		const response = (difficulties: unknown[]) =>
			testFetchContext(
				async () => Response.json({ points: 0, maxPoints: 0, difficulties }),
				'session-id'
			);
		const difficulty = (name: string) => ({ difficulty: name, points: 0, maxPoints: 0 });

		await expect(
			getCourseStudentPoints(response([difficulty('hard'), difficulty('easy')]), 42, 7)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
		await expect(
			getCourseStudentPoints(response([difficulty('easy'), difficulty('easy')]), 42, 7)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
		await expect(
			getCourseStudentPoints(
				response(
					Array.from({ length: COURSE_STRUCTURE_LIMITS.difficulties + 1 }, (_, index) =>
						difficulty(`difficulty-${String(index).padStart(3, '0')}`)
					)
				),
				42,
				7
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});

	it('rejects a user-tag catalog beyond the configured course limit', async () => {
		const tags = Array.from({ length: STUDENT_ROSTER_LIMITS.tags + 1 }, (_, index) => ({
			slug: `tag-${index}`,
			name: `Tag ${index}`,
			description: '',
			color: '',
			fontWhite: false
		}));

		await expect(
			getCourseUserTags(
				testFetchContext(async () => Response.json(tags), 'session-id'),
				42
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});
});

function student(id: number) {
	return {
		id,
		username: `student-${id}`,
		fullName: `Student ${id}`,
		email: `student-${id}@example.invalid`,
		studentId: String(id),
		tagSlugs: [],
		participantPageUrl: null
	};
}
