import { describe, expect, it, vi } from 'vitest';
import { testFetchContext } from '$lib/server/test-fixtures';
import { loadCourseCatalog, loadCourseCreationCatalog } from './course-catalog-page.server';

const publicCourse = {
	id: 3,
	slug: 'test-course',
	name: 'Test Course',
	languages: ['en'],
	ltiLoginUrl: 'https://plus.example/test-course/master/lti-login/1/'
};

describe('course catalog page', () => {
	it('keeps the catalog available when configuration discovery is forbidden', async () => {
		const fetch = vi.fn(async (input: RequestInfo | URL) => {
			const url = String(input);
			if (url.endsWith('/courses/all')) {
				return Response.json({
					aplusUrl: 'https://plus.example',
					courses: [publicCourse],
					nextCursor: null
				});
			}
			if (url.endsWith('/courses')) {
				return Response.json({
					aplusUrl: 'https://plus.example',
					courses: [
						{
							...publicCourse,
							highlightLanguages: ['python'],
							role: 'STUDENT',
							available: true
						}
					],
					nextCursor: null
				});
			}
			if (url.endsWith('/course-configurations')) {
				return Response.json({ code: 'insufficient_role' }, { status: 403 });
			}
			return new Response(null, { status: 404 });
		});

		const result = await loadCourseCatalog(testFetchContext(fetch, 'student-session'));

		expect(result.signedIn).toBe(true);
		expect(result.courses).toEqual([
			expect.objectContaining({ id: 3, role: 'STUDENT', available: true })
		]);
		expect(result.cursors).toEqual({ public: null, owned: null, discovery: null });
		expect(fetch.mock.calls.map(([input]) => String(input))).toContain(
			'http://localhost:8088/internal/frontend/course-configurations'
		);
	});

	it('loads every owned and configurable course page for course creation', async () => {
		const fetch = vi.fn(async (input: RequestInfo | URL) => {
			const url = new URL(String(input));
			const cursor = url.searchParams.get('cursor');
			if (url.pathname.endsWith('/courses')) {
				return Response.json({
					aplusUrl: 'https://plus.example',
					courses: [
						{
							...publicCourse,
							id: cursor ? 4 : 3,
							slug: cursor ? 'second-source' : 'first-source',
							name: cursor ? 'Second source' : 'First source',
							highlightLanguages: [],
							role: 'TEACHER',
							available: true
						}
					],
					nextCursor: cursor ? null : '3'
				});
			}
			if (url.pathname.endsWith('/course-configurations')) {
				return Response.json({
					courses: [
						{
							id: cursor ? 12 : 11,
							name: cursor ? 'Second target' : 'First target',
							code: null,
							htmlUrl: null,
							configured: false
						}
					],
					nextCursor: cursor ? null : '11'
				});
			}
			return new Response(null, { status: 404 });
		});

		const result = await loadCourseCreationCatalog(testFetchContext(fetch, 'teacher-session'));

		expect(result.discovery.map(({ id }) => id)).toEqual([11, 12]);
		expect(result.configuredCourses.map(({ id }) => id)).toEqual([3, 4]);
		expect(fetch).toHaveBeenCalledTimes(4);
	});
});
