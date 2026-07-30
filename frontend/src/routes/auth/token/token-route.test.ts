import type { RequestEvent } from '@sveltejs/kit';
import { describe, expect, it, vi } from 'vitest';
import { testCookies, testFetch } from '$lib/server/test-fixtures';
import { DELETE, POST } from './+server';

type TokenRouteEvent = Pick<RequestEvent, 'cookies' | 'fetch' | 'request' | 'url'>;

function tokenRouteEvent(
	backend: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>,
	init: {
		method?: 'DELETE' | 'POST';
		sessionId?: string;
		signal?: AbortSignal;
		body?: string;
		contentType?: string;
	} = {}
): TokenRouteEvent {
	const method = init.method ?? 'POST';
	return {
		cookies: testCookies(init.sessionId),
		fetch: testFetch(backend),
		request: new Request('http://localhost/auth/token', {
			method,
			headers: {
				'Content-Type': init.contentType ?? 'application/json',
				'X-Request-ID': 'browser-request'
			},
			body: method === 'POST' ? (init.body ?? JSON.stringify({ token: 'aplus-token' })) : undefined,
			signal: init.signal
		}),
		url: new URL('http://localhost/auth/token')
	};
}

describe('token authentication route', () => {
	it.each([
		['malformed JSON', { body: '{' }, 400, 'invalid_request'],
		['an unsupported content type', { contentType: 'text/plain' }, 415, 'unsupported_media_type'],
		[
			'an oversized body',
			{ body: JSON.stringify({ token: 'a'.repeat(17 * 1024) }) },
			413,
			'payload_too_large'
		]
	] as const)(
		'rejects %s before contacting the session service',
		async (_label, init, status, code) => {
			const backend = vi.fn(async () => Response.json({}));
			const response = await POST(tokenRouteEvent(backend, init));

			expect(response.status).toBe(status);
			await expect(response.json()).resolves.toEqual({
				ok: false,
				code,
				requestId: 'browser-request'
			});
			expect(backend).not.toHaveBeenCalled();
		}
	);

	it('returns invalid_token only for rejected A+ credentials', async () => {
		const response = await POST(
			tokenRouteEvent(async () =>
				Response.json({ code: 'invalid_token', requestId: 'backend-request' }, { status: 401 })
			)
		);

		expect(response.status).toBe(401);
		await expect(response.json()).resolves.toEqual({
			ok: false,
			code: 'invalid_token',
			requestId: 'backend-request'
		});
	});

	it('reports session service failures without blaming the credentials', async () => {
		const response = await POST(
			tokenRouteEvent(async () =>
				Response.json(
					{ code: 'session_creation_disabled', requestId: 'backend-request' },
					{ status: 503 }
				)
			)
		);

		expect(response.status).toBe(503);
		await expect(response.json()).resolves.toEqual({
			ok: false,
			code: 'sign_in_unavailable',
			requestId: 'backend-request'
		});
	});

	it('preserves request cancellation during session creation', async () => {
		const controller = new AbortController();
		const cancellation = new DOMException('The operation was aborted', 'AbortError');
		const event = tokenRouteEvent(
			async () => {
				controller.abort(cancellation);
				throw cancellation;
			},
			{ signal: controller.signal }
		);

		await expect(POST(event)).rejects.toBe(cancellation);
	});

	it('clears the browser session and reports when backend revocation is unavailable', async () => {
		const event = tokenRouteEvent(
			async () => {
				throw new Error('network unavailable');
			},
			{ method: 'DELETE', sessionId: 'session-id' }
		);
		const response = await DELETE(event);

		expect(response.status).toBe(503);
		await expect(response.json()).resolves.toEqual({
			ok: false,
			code: 'sign_out_incomplete',
			requestId: 'browser-request'
		});
		expect(event.cookies.delete).toHaveBeenCalledExactlyOnceWith('hanami_session', {
			path: '/',
			secure: false
		});
	});

	it('does not reflect an unsafe backend request ID in the sign-out response', async () => {
		const event = tokenRouteEvent(
			async () =>
				Response.json(
					{ code: 'backend_unavailable', requestId: 'unsafe backend request ID' },
					{ status: 503, headers: { 'x-request-id': 'unsafe backend header' } }
				),
			{ method: 'DELETE', sessionId: 'session-id' }
		);

		const response = await DELETE(event);

		expect(response.status).toBe(503);
		await expect(response.json()).resolves.toEqual({
			ok: false,
			code: 'sign_out_incomplete',
			requestId: 'browser-request'
		});
	});

	it('treats a session already rejected by the backend as signed out', async () => {
		const event = tokenRouteEvent(
			async () =>
				Response.json({ code: 'invalid_session', requestId: 'backend-request' }, { status: 401 }),
			{ method: 'DELETE', sessionId: 'session-id' }
		);

		const response = await DELETE(event);

		expect(response.status).toBe(200);
		await expect(response.json()).resolves.toEqual({ ok: true });
		expect(event.cookies.delete).toHaveBeenCalledExactlyOnceWith('hanami_session', {
			path: '/',
			secure: false
		});
	});

	it('does not contact the backend when the browser has no session', async () => {
		const backend = vi.fn(async () => new Response(null, { status: 204 }));
		const event = tokenRouteEvent(backend, { method: 'DELETE' });

		const response = await DELETE(event);

		expect(response.status).toBe(200);
		expect(backend).not.toHaveBeenCalled();
		expect(event.cookies.delete).toHaveBeenCalledExactlyOnceWith('hanami_session', {
			path: '/',
			secure: false
		});
	});

	it('revokes with a bounded signal independent of the aborted browser request', async () => {
		const incoming = new AbortController();
		incoming.abort(new Error('browser disconnected'));
		const timeout = vi.spyOn(AbortSignal, 'timeout');
		const revocationSignals: AbortSignal[] = [];
		const event = tokenRouteEvent(
			async (_input, init) => {
				revocationSignals.push(init?.signal as AbortSignal);
				return new Response(null, { status: 204 });
			},
			{ method: 'DELETE', sessionId: 'session-id', signal: incoming.signal }
		);

		const response = await DELETE(event);

		expect(response.status).toBe(200);
		expect(timeout).toHaveBeenCalledWith(5_000);
		expect(revocationSignals).toHaveLength(1);
		expect(revocationSignals[0]).not.toBe(incoming.signal);
		expect(revocationSignals[0]?.aborted).toBe(false);
		expect(event.cookies.delete).toHaveBeenCalledExactlyOnceWith('hanami_session', {
			path: '/',
			secure: false
		});
		timeout.mockRestore();
	});
});
