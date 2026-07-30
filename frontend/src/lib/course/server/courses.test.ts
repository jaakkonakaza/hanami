import { describe, expect, it } from 'vitest';
import {
	getAllCourses,
	getCourse,
	getCourseBySlug,
	getCourseStaff,
	getCourses,
	getPublicCourseBySlug
} from './courses.server';
import { testFetchContext } from '$lib/server/test-fixtures';
import { COURSE_PAGE_MAX_LIMIT } from '$lib/course/course-pagination';
import { COURSE_CONFIGURATION_LIMITS } from '$lib/course/course-configuration-validation';

const course = {
	id: 1,
	slug: 'programming-1',
	name: 'Programming 1',
	languages: ['en'],
	highlightLanguages: ['python'],
	role: 'TEACHER',
	available: true
};

describe('course response boundary', () => {
	it('accepts owned course responses with safe identifiers and origins', async () => {
		const response = await getCourses(
			testFetchContext(
				async () =>
					Response.json({
						aplusUrl: 'https://plus.example',
						courses: [course],
						nextCursor: null
					}),
				'session-id'
			)
		);

		expect(response).toEqual({
			aplusUrl: 'https://plus.example',
			courses: [course],
			nextCursor: null
		});
	});

	it('accepts the maximum course page and rejects one additional item', async () => {
		const courses = Array.from({ length: COURSE_PAGE_MAX_LIMIT }, (_, index) => ({
			...course,
			id: index + 1,
			slug: `course-${index + 1}`
		}));
		const response = (items: typeof courses) =>
			Response.json({
				aplusUrl: 'https://plus.example',
				courses: items,
				nextCursor: String(Number.MAX_SAFE_INTEGER)
			});

		await expect(
			getCourses(testFetchContext(async () => response(courses), 'session-id'))
		).resolves.toMatchObject({ courses });
		await expect(
			getCourses(testFetchContext(async () => response([...courses, course]), 'session-id'))
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});

	it.each(['0', '-1', '01', '1.5', '9007199254740992'])(
		'rejects malformed course page cursor %s',
		async (nextCursor) => {
			await expect(
				getCourses(
					testFetchContext(
						async () =>
							Response.json({
								aplusUrl: 'https://plus.example',
								courses: [],
								nextCursor
							}),
						'session-id'
					)
				)
			).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
		}
	);

	it.each([1.5, Number.MAX_SAFE_INTEGER + 1])('rejects unsafe course id %s', async (id) => {
		await expect(
			getCourses(
				testFetchContext(
					async () =>
						Response.json({
							aplusUrl: 'https://plus.example',
							courses: [{ ...course, id }],
							nextCursor: null
						}),
					'session-id'
				)
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});

	it.each([
		{ ...course, languages: [] },
		{ ...course, languages: ['en', 'en'] },
		{ ...course, highlightLanguages: ['python', 'python'] },
		{ ...course, name: 'x'.repeat(COURSE_CONFIGURATION_LIMITS.nameChars + 1) }
	])('rejects invalid bounded course metadata', async (invalidCourse) => {
		await expect(
			getCourses(
				testFetchContext(
					async () =>
						Response.json({
							aplusUrl: 'https://plus.example',
							courses: [invalidCourse],
							nextCursor: null
						}),
					'session-id'
				)
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});

	it('bounds and deduplicates the configured staff response', async () => {
		const grader = {
			userId: 1,
			username: 'grader',
			fullName: 'Grader',
			role: 'ASSISTANT',
			languages: ['en'],
			feedbackTags: [],
			gradingTags: []
		};
		for (const graders of [
			[grader, { ...grader }],
			Array.from({ length: COURSE_CONFIGURATION_LIMITS.graders + 1 }, (_, index) => ({
				...grader,
				userId: index + 1
			}))
		]) {
			await expect(
				getCourseStaff(
					testFetchContext(async () => Response.json(graders), 'session-id'),
					42
				)
			).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
		}
	});

	it.each(['/relative', 'javascript:alert(1)', 'https://user@plus.example'])(
		'rejects unsafe A+ URL %s',
		async (aplusUrl) => {
			await expect(
				getAllCourses(
					testFetchContext(async () => Response.json({ aplusUrl, courses: [], nextCursor: null }))
				)
			).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
		}
	);

	it('accepts same-origin LTI login URLs at the configured endpoint', async () => {
		const response = await getAllCourses(
			testFetchContext(async () =>
				Response.json({
					aplusUrl: 'https://plus.example',
					courses: [
						{
							id: 1,
							slug: 'programming-1',
							name: 'Programming 1',
							languages: ['en'],
							ltiLoginUrl: 'https://plus.example/course/lti-login/7/'
						}
					],
					nextCursor: null
				})
			)
		);

		expect(response.courses[0]?.ltiLoginUrl).toBe('https://plus.example/course/lti-login/7/');
	});

	it('rejects cross-origin and malformed LTI login URLs', async () => {
		for (const ltiLoginUrl of [
			'https://evil.example/course/lti-login/7/',
			'https://plus.example/not-lti',
			'javascript:alert(1)'
		]) {
			await expect(
				getAllCourses(
					testFetchContext(async () =>
						Response.json({
							aplusUrl: 'https://plus.example',
							courses: [
								{
									id: 1,
									slug: 'programming-1',
									name: 'Programming 1',
									languages: ['en'],
									ltiLoginUrl
								}
							],
							nextCursor: null
						})
					)
				)
			).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
		}
	});

	it('uses point endpoints instead of scanning a catalog page', async () => {
		const paths: string[] = [];
		const ctx = testFetchContext(async (input) => {
			const path = new URL(String(input)).pathname;
			paths.push(path);
			return Response.json({
				aplusUrl: 'https://plus.example',
				course
			});
		}, 'session-id');

		await getCourse(ctx, 1);
		await getCourseBySlug(ctx, 'programming-1');

		expect(paths).toEqual([
			'/internal/frontend/courses/1/catalog',
			'/internal/frontend/courses/by-slug/programming-1'
		]);
	});

	it.each(['', '0', '-1', '1.5', '9007199254740992', 0, Number.MAX_SAFE_INTEGER + 1])(
		'rejects invalid course lookup id %s before dispatch',
		async (courseId) => {
			let dispatched = false;
			await expect(
				getCourse(
					testFetchContext(async () => {
						dispatched = true;
						return Response.json({});
					}, 'session-id'),
					courseId
				)
			).rejects.toThrow('Course ID must be a positive safe integer');
			expect(dispatched).toBe(false);
		}
	);

	it('uses the service-authenticated public point endpoint', async () => {
		let requestedPath = '';
		const result = await getPublicCourseBySlug(
			testFetchContext(async (input) => {
				requestedPath = new URL(String(input)).pathname;
				return Response.json({
					aplusUrl: 'https://plus.example',
					course: {
						id: 1,
						slug: 'programming-1',
						name: 'Programming 1',
						languages: ['en'],
						ltiLoginUrl: null
					}
				});
			}),
			'programming-1'
		);

		expect(requestedPath).toBe('/internal/frontend/courses/all/programming-1');
		expect(result?.course.id).toBe(1);
	});
});
