import { describe, expect, it, vi } from 'vitest';
import { ResponseBodyTooLargeError } from '$lib/http/bounded-response';
import { revokeBrowserSession } from './signout';

describe('browser sign-out client', () => {
	it('reports a confirmed sign-out without decoding an optional success body', async () => {
		const fetcher = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));

		await expect(revokeBrowserSession(fetcher)).resolves.toBe('complete');
		expect(fetcher).toHaveBeenCalledWith('/auth/token', { method: 'DELETE' });
	});

	it('recognizes only the owned incomplete-revocation contract', async () => {
		const fetcher = vi
			.fn()
			.mockResolvedValue(
				Response.json(
					{ ok: false, code: 'sign_out_incomplete', requestId: 'request-123' },
					{ status: 503 }
				)
			);

		await expect(revokeBrowserSession(fetcher)).resolves.toBe('incomplete');
	});

	it.each([
		['another status', new Response(null, { status: 502 }), 'Sign-out failed'],
		[
			'another error code',
			Response.json(
				{ ok: false, code: 'sign_in_unavailable', requestId: 'request-123' },
				{ status: 503 }
			),
			'Invalid type'
		],
		[
			'an unsafe request ID',
			Response.json(
				{ ok: false, code: 'sign_out_incomplete', requestId: 'unsafe request ID' },
				{ status: 503 }
			),
			'Invalid request ID'
		],
		[
			'an unexpected field',
			Response.json(
				{
					ok: false,
					code: 'sign_out_incomplete',
					requestId: 'request-123',
					detail: 'internal failure'
				},
				{ status: 503 }
			),
			'Invalid key'
		],
		[
			'a non-JSON body',
			new Response('unavailable', { status: 503, headers: { 'content-type': 'text/plain' } }),
			'Sign-out returned an invalid response'
		]
	] as const)('rejects %s', async (_name, response, message) => {
		await expect(revokeBrowserSession(vi.fn().mockResolvedValue(response))).rejects.toThrow(
			message
		);
	});

	it('bounds the incomplete response body', async () => {
		const response = new Response('x'.repeat(4 * 1024 + 1), {
			status: 503,
			headers: { 'content-type': 'application/json' }
		});

		await expect(revokeBrowserSession(vi.fn().mockResolvedValue(response))).rejects.toMatchObject({
			message: 'Sign-out returned an oversized response',
			cause: expect.any(ResponseBodyTooLargeError)
		});
	});
});
