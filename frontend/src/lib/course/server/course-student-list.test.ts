import { describe, expect, it, vi } from 'vitest';
import { coursePreferenceScope, EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
import { loadCourseStudents } from './course-student-list.server';
import { testCookies, testFetch, testRequestContext } from '$lib/server/test-fixtures';

const course = {
	id: 7,
	slug: 'test',
	name: 'Test',
	languages: ['en'],
	highlightLanguages: ['python'],
	role: 'ASSISTANT' as const,
	available: true
};

function context() {
	const fetch = vi.fn(async (input: RequestInfo | URL) => {
		const url = String(input);
		if (url.endsWith('/staff')) {
			return Response.json([
				{
					userId: 42,
					username: 'assistant',
					fullName: 'Assistant',
					role: 'ASSISTANT',
					languages: ['en'],
					feedbackTags: ['andy'],
					gradingTags: []
				}
			]);
		}
		if (url.endsWith('/usertags')) {
			return Response.json([
				{
					slug: 'andy',
					name: "Andy's group",
					description: '',
					color: '#f0a',
					fontWhite: false
				}
			]);
		}
		if (url.includes('/students?')) {
			return Response.json({
				students: [],
				total: 0,
				nextCursor: null,
				fetchedAtMillis: 1,
				freshness: 'fresh',
				refreshing: false
			});
		}
		return new Response(null, { status: 404 });
	});
	return {
		ctx: {
			fetch: testFetch(fetch),
			cookies: testCookies('session-id'),
			...testRequestContext()
		},
		fetch
	};
}

describe('loadCourseStudents', () => {
	it("applies an assistant's default tag to the canonical student query", async () => {
		const { ctx, fetch } = context();
		const result = await loadCourseStudents(ctx, course, 42, EMPTY_USER_PREFERENCES);

		expect(result.activeTags).toEqual(['andy']);
		expect(String(fetch.mock.calls.at(-1)?.[0])).toContain('limit=50&tag=andy');
	});

	it('honors a saved explicit no-filter preference', async () => {
		const { ctx, fetch } = context();
		const preferences = {
			...EMPTY_USER_PREFERENCES,
			filters: { [coursePreferenceScope('feedbacks', course.id)]: { tags: [] } }
		};
		const result = await loadCourseStudents(ctx, course, 42, preferences);

		expect(result.activeTags).toEqual([]);
		expect(String(fetch.mock.calls.at(-1)?.[0])).not.toContain('&tag=');
	});

	it("applies a registry teacher's default tag to the canonical student query", async () => {
		const { ctx, fetch } = context();
		const teacherCourse = { ...course, role: 'TEACHER' as const };
		const result = await loadCourseStudents(ctx, teacherCourse, 42, EMPTY_USER_PREFERENCES);

		expect(result.defaultTag).toBe('andy');
		expect(result.activeTags).toEqual(['andy']);
		expect(String(fetch.mock.calls.at(-1)?.[0])).toContain('limit=50&tag=andy');
	});

	it('applies no default filter for a teacher outside the staff registry', async () => {
		const { ctx, fetch } = context();
		const teacherCourse = { ...course, role: 'TEACHER' as const };
		const result = await loadCourseStudents(ctx, teacherCourse, 7, EMPTY_USER_PREFERENCES);

		expect(result.defaultTag).toBeNull();
		expect(result.activeTags).toEqual([]);
		expect(String(fetch.mock.calls.at(-1)?.[0])).not.toContain('&tag=');
	});

	it("does not reuse another course's saved tag", async () => {
		const { ctx } = context();
		const preferences = {
			...EMPTY_USER_PREFERENCES,
			filters: { [coursePreferenceScope('feedbacks', 99)]: { tag: null } }
		};

		const result = await loadCourseStudents(ctx, course, 42, preferences);

		expect(result.activeTags).toEqual(['andy']);
	});

	it('passes every active tag to the bounded canonical student query', async () => {
		const fetch = vi.fn(async (input: RequestInfo | URL) => {
			const url = String(input);
			if (url.endsWith('/staff')) {
				return Response.json([
					{
						userId: 42,
						username: 'assistant',
						fullName: 'Assistant',
						role: 'ASSISTANT',
						languages: ['fi'],
						feedbackTags: ['andy'],
						gradingTags: []
					}
				]);
			}
			if (url.endsWith('/usertags')) {
				return Response.json([
					{
						slug: 'andy',
						name: "Andy's group",
						description: '',
						color: '#f0a',
						fontWhite: false
					},
					{
						slug: 'fi',
						name: 'Finnish',
						description: '',
						color: '#00a',
						fontWhite: true
					}
				]);
			}
			if (url.includes('/students?')) {
				return Response.json({
					students: [
						{
							id: 1,
							username: 'one',
							fullName: null,
							email: null,
							studentId: null,
							tagSlugs: ['andy', 'fi'],
							participantPageUrl: null
						}
					],
					total: 1,
					nextCursor: null,
					fetchedAtMillis: 1,
					freshness: 'fresh',
					refreshing: false
				});
			}
			return new Response(null, { status: 404 });
		});
		const ctx = {
			fetch: testFetch(fetch),
			cookies: testCookies('session-id'),
			...testRequestContext()
		};

		const result = await loadCourseStudents(ctx, course, 42, EMPTY_USER_PREFERENCES, [
			'andy',
			'fi'
		]);

		expect(result.activeTags).toEqual(['andy', 'fi']);
		expect(result.students.map((student) => student.id)).toEqual([1]);
		expect(result.total).toBe(1);
		expect(String(fetch.mock.calls.at(-1)?.[0])).toContain('limit=50&tag=andy&tag=fi');
	});
});
