import { describe, expect, it, vi } from 'vitest';
import { BackendRequestError } from '$lib/server/backend';
import { testCookies } from '$lib/server/test-fixtures';

const { getCourse } = vi.hoisted(() => ({ getCourse: vi.fn() }));

vi.mock('$lib/course/course.server', () => ({ getCourse }));

import { GET } from './+server';

function event(context: string | null) {
	const url = new URL('http://localhost/signin/complete');
	if (context !== null) url.searchParams.set('context', context);
	return {
		cookies: testCookies(),
		fetch: vi.fn(),
		isRemoteRequest: false,
		request: new Request(url, { headers: { 'X-Request-ID': 'request-1' } }),
		url
	};
}

describe('LTI completion route', () => {
	it('resolves a direct launch context to the canonical course slug', async () => {
		getCourse.mockResolvedValue({
			aplusUrl: 'https://plus.example',
			course: { id: 42, slug: 'programming-1', name: 'Programming 1' }
		});

		await expect(GET(event('42'))).rejects.toMatchObject({
			status: 303,
			location: '/programming-1'
		});
	});

	it.each([null, 'invalid', String(Number.MAX_SAFE_INTEGER + 1), '43'])(
		'returns home for an unknown context %s',
		async (context) => {
			getCourse.mockRejectedValue(new BackendRequestError(404, { code: 'not_found' }));

			await expect(GET(event(context))).rejects.toMatchObject({ status: 303, location: '/' });
		}
	);

	it('returns home for a launch context the user cannot access', async () => {
		getCourse.mockRejectedValue(new BackendRequestError(403, { code: 'forbidden' }));

		await expect(GET(event('42'))).rejects.toMatchObject({ status: 303, location: '/' });
	});

	it('propagates backend failures instead of masking them as a redirect', async () => {
		getCourse.mockRejectedValue(new BackendRequestError(502, { code: 'bad_gateway' }));

		await expect(GET(event('42'))).rejects.toBeInstanceOf(BackendRequestError);
	});
});
