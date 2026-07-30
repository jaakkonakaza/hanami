import { describe, expect, it, vi } from 'vitest';

vi.mock(import('$lib/server/config'), () => ({
	BACKEND_URL: 'http://backend.test',
	FRONTEND_SERVICE_SECRET: 'frontend-service-secret-with-32-bytes'
}));

import { testFetchContext } from '$lib/server/test-fixtures';
import { findStudentName } from './review-load.server';

describe('findStudentName', () => {
	it('returns null only when the student does not exist', async () => {
		const ctx = testFetchContext(async () => new Response(null, { status: 404 }), 'session-id');

		await expect(findStudentName(ctx, 42, '7')).resolves.toBeNull();
	});

	it('preserves backend failures and their request identifier', async () => {
		const ctx = testFetchContext(
			async () =>
				Response.json(
					{ code: 'aplus_unavailable', detail: 'A+ is unavailable', requestId: 'backend-request' },
					{ status: 503, headers: { 'x-request-id': 'backend-request' } }
				),
			'session-id'
		);

		await expect(findStudentName(ctx, 42, '7')).rejects.toMatchObject({
			status: 503,
			body: { code: 'aplus_unavailable', requestId: 'backend-request' }
		});
	});
});
