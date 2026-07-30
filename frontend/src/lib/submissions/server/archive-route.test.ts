import { beforeEach, describe, expect, it, vi } from 'vitest';
import { testCookies, testFetch } from '$lib/server/test-fixtures';

const mocks = vi.hoisted(() => ({
	backendFetch: vi.fn(),
	getCourseBySlug: vi.fn(async () => ({ course: { id: 7 } }))
}));

vi.mock('$lib/server/backend', async (importOriginal) => ({
	...(await importOriginal<typeof import('$lib/server/backend')>()),
	backendFetch: mocks.backendFetch
}));
vi.mock('$lib/course/course.server', () => ({ getCourseBySlug: mocks.getCourseBySlug }));

import { getSubmissionArchive } from './archive-route.server';
import { InvalidSessionError } from '$lib/server/backend';

function request() {
	return getSubmissionArchive({
		fetch: testFetch(async () => {
			throw new Error('fetch is mocked at the adapter boundary');
		}),
		cookies: testCookies('session-id'),
		request: new Request(
			'https://hanami.test/def/grading/101/submissions/5002/archive?student=42',
			{ headers: { 'X-Request-ID': 'archive-request' } }
		),
		isRemoteRequest: false,
		params: { courseCode: 'def', exerciseId: '101', submissionId: '5002' },
		url: new URL('https://hanami.test/def/grading/101/submissions/5002/archive?student=42')
	});
}

describe('submission archive proxy', () => {
	beforeEach(() => {
		mocks.backendFetch.mockReset();
	});

	it('returns to the grading workspace when the backend request fails', async () => {
		mocks.backendFetch.mockRejectedValue(new Error('unavailable'));

		await expect(request()).rejects.toMatchObject({
			status: 303,
			location: '/def/grading/101?student=42&archiveError=1'
		});
	});

	it('preserves the invalid-session flow', async () => {
		const error = new InvalidSessionError();
		mocks.backendFetch.mockRejectedValue(error);

		await expect(request()).rejects.toBe(error);
	});

	it('returns to the grading workspace when the backend rejects the archive', async () => {
		mocks.backendFetch.mockResolvedValue(new Response('too large', { status: 400 }));

		await expect(request()).rejects.toMatchObject({
			status: 303,
			location: '/def/grading/101?student=42&archiveError=1'
		});
	});

	it('forwards validated archive metadata and its unbuffered body', async () => {
		mocks.backendFetch.mockResolvedValue(
			new Response('zip', {
				headers: {
					'Content-Type': 'application/zip',
					'Content-Disposition': 'attachment; filename="submission.zip"',
					'Content-Length': '3'
				}
			})
		);

		const response = await request();
		expect(response.headers.get('content-type')).toBe('application/zip');
		expect(response.headers.get('content-disposition')).toBe(
			'attachment; filename="submission.zip"'
		);
		expect(response.headers.get('content-length')).toBe('3');
		expect(response.headers.get('cache-control')).toBe('private, no-store');
		expect(await response.text()).toBe('zip');
	});
});
