import { describe, expect, it } from 'vitest';
import { configuration } from '../course-configuration-test-fixtures';
import { testFetchContext } from '$lib/server/test-fixtures';
import {
	getCourseConfigurations,
	getCourseDraftContext,
	getCourseSettings,
	getGradersCsv,
	refreshCourseTags,
	saveCourseSettings
} from './course-settings.server';
import { COURSE_PAGE_MAX_LIMIT } from '$lib/course/course-pagination';

describe('course settings transport', () => {
	it('bounds configuration discovery pages and validates their cursor', async () => {
		const courses = Array.from({ length: COURSE_PAGE_MAX_LIMIT }, (_, index) => ({
			id: index + 1,
			name: `Course ${index + 1}`,
			code: null,
			htmlUrl: null,
			configured: false
		}));
		const response = (items: typeof courses, nextCursor: string | null) =>
			testFetchContext(async () => Response.json({ courses: items, nextCursor }), 'session-id');

		await expect(
			getCourseConfigurations(response(courses, String(Number.MAX_SAFE_INTEGER)))
		).resolves.toMatchObject({ courses });
		await expect(
			getCourseConfigurations(response([...courses, courses[0]], null))
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
		await expect(getCourseConfigurations(response([], '01'))).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response' }
		});
	});

	it('loads grader CSV through the generated operation', async () => {
		let requestedUrl = '';
		let requestedHeaders = new Headers();
		const csv = await getGradersCsv(
			testFetchContext(async (input, init) => {
				requestedUrl = String(input);
				requestedHeaders = new Headers(init?.headers);
				return new Response('id;name\n7;Ada', { headers: { 'Content-Type': 'text/csv' } });
			}, 'session-id'),
			42
		);

		expect(requestedUrl).toBe('http://localhost:8088/internal/frontend/courses/42/settings');
		expect(requestedHeaders.get('accept')).toBe('text/csv');
		expect(requestedHeaders.get('authorization')).toBe('Bearer session-id');
		expect(csv).toBe('id;name\n7;Ada');
	});

	it('returns a typed conflict with the safe backend detail', async () => {
		const result = await saveCourseSettings(
			testFetchContext(
				async () =>
					Response.json(
						{
							code: 'revision_conflict',
							detail: 'Settings changed in another session',
							requestId: 'settings-request'
						},
						{ status: 409 }
					),
				'session-id'
			),
			42,
			configuration({ id: 42 })
		);

		expect(result).toEqual({
			ok: false,
			conflict: true,
			error: 'Settings changed in another session',
			failure: {
				status: 409,
				code: 'revision_conflict',
				detail: 'Settings changed in another session',
				requestId: 'settings-request',
				fieldErrors: undefined
			}
		});
	});

	it.each([
		configuration({ id: 1.5 }),
		configuration({ revision: Number.MAX_SAFE_INTEGER + 1 }),
		configuration({ courseConfigUrl: 'javascript:alert(1)' })
	])('rejects malformed course settings responses', async (body) => {
		await expect(
			getCourseSettings(
				testFetchContext(async () => Response.json(body), 'session-id'),
				42
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});

	it('rejects unsafe template catalog counts', async () => {
		await expect(
			getCourseDraftContext(
				testFetchContext(
					async () =>
						Response.json({
							tags: [],
							ltiLoginUrl: null,
							templateStatus: {
								source: null,
								state: 'READY',
								discoveredModules: Number.MAX_SAFE_INTEGER + 1,
								cachedModules: 0,
								failedModules: 0,
								lastSuccessfulCheckAt: 1,
								errorCode: null,
								effectiveExtensions: []
							}
						}),
					'session-id'
				),
				42
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});

	it('rejects unsafe refresh job timestamps', async () => {
		await expect(
			refreshCourseTags(
				testFetchContext(
					async () =>
						Response.json({
							id: 'refresh-1',
							courseId: 42,
							kind: 'tags',
							phase: 'ready',
							updatedAtMillis: Number.MAX_SAFE_INTEGER + 1
						}),
					'session-id'
				),
				42,
				1
			)
		).rejects.toMatchObject({ status: 502, body: { code: 'invalid_backend_response' } });
	});
});
