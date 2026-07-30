import type { RequestEvent } from '@sveltejs/kit';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { testCookies, testFetch } from '$lib/server/test-fixtures';
import { GET as getRefreshJob } from './+server';
import { GET as getRefreshEvents } from './events/+server';

type RefreshJobRouteEvent = Pick<
	RequestEvent,
	'cookies' | 'fetch' | 'isRemoteRequest' | 'request'
> & { params: { courseId: string; jobId: string } };

function event(
	backend: (input: RequestInfo | URL, init?: RequestInit) => Promise<Response>
): RefreshJobRouteEvent {
	return {
		cookies: testCookies('session-id'),
		fetch: testFetch(backend),
		isRemoteRequest: false,
		params: { courseId: '42', jobId: 'refresh-1' },
		request: new Request('http://localhost/api/courses/42/settings/refresh-jobs/refresh-1', {
			headers: { 'X-Request-ID': 'browser-request' }
		})
	};
}

const job = {
	id: 'refresh-1',
	courseId: 42,
	kind: 'tags',
	phase: 'fetching-tags',
	updatedAtMillis: 1_752_600_000_000
};

afterEach(() => vi.restoreAllMocks());

describe('course refresh job routes', () => {
	it('loads and validates the current job through the generated operation', async () => {
		let requestedUrl = '';
		const response = await getRefreshJob(
			event(async (input) => {
				requestedUrl = String(input);
				return Response.json(job);
			})
		);

		expect(requestedUrl).toBe(
			'http://localhost:8088/internal/frontend/courses/42/settings/refresh-jobs/refresh-1'
		);
		expect(response.status).toBe(200);
		expect(response.headers.get('cache-control')).toBe('no-store');
		await expect(response.json()).resolves.toEqual(job);
	});

	it('preserves a bounded backend refusal for recovery polling', async () => {
		const response = await getRefreshJob(
			event(async () =>
				Response.json({ code: 'not_found', requestId: 'backend-request' }, { status: 404 })
			)
		);

		expect(response.status).toBe(404);
		await expect(response.json()).resolves.toEqual({
			code: 'not_found',
			requestId: 'backend-request'
		});
	});

	it('proxies a validated event stream with a bounded timeout', async () => {
		const timeout = vi.spyOn(AbortSignal, 'timeout');
		let accept = '';
		const response = await getRefreshEvents(
			event(async (_input, init) => {
				accept = new Headers(init?.headers).get('accept') ?? '';
				return new Response('event: completed\ndata: done\n\n', {
					headers: { 'Content-Type': 'text/event-stream; charset=utf-8' }
				});
			})
		);

		expect(response.status).toBe(200);
		expect(response.headers.get('content-type')).toBe('text/event-stream; charset=utf-8');
		expect(response.headers.get('cache-control')).toBe('no-store, no-transform');
		expect(accept).toBe('text/event-stream');
		expect(timeout).toHaveBeenCalledWith(10 * 60_000);
		await expect(response.text()).resolves.toBe('event: completed\ndata: done\n\n');
	});

	it.each([
		[
			'a missing body',
			() => new Response(null, { headers: { 'Content-Type': 'text/event-stream' } })
		],
		[
			'an unexpected status',
			() =>
				new Response('event: completed\n\n', {
					status: 201,
					headers: { 'Content-Type': 'text/event-stream' }
				})
		]
	] as const)('rejects a successful stream with %s', async (_label, backendResponse) => {
		const response = await getRefreshEvents(event(async () => backendResponse()));

		expect(response.status).toBe(502);
		await expect(response.json()).resolves.toMatchObject({ code: 'invalid_backend_response' });
	});

	it('cancels a successful response with the wrong media type', async () => {
		let cancelled = false;
		const body = new ReadableStream<Uint8Array>({
			cancel() {
				cancelled = true;
			}
		});
		const response = await getRefreshEvents(
			event(async () => new Response(body, { headers: { 'Content-Type': 'text/plain' } }))
		);

		expect(response.status).toBe(502);
		expect(cancelled).toBe(true);
	});

	it('preserves a bounded non-success event response', async () => {
		const response = await getRefreshEvents(
			event(async () =>
				Response.json({ code: 'not_found', requestId: 'backend-request' }, { status: 404 })
			)
		);

		expect(response.status).toBe(404);
		expect(response.headers.get('content-type')).toBe('application/json');
		await expect(response.json()).resolves.toEqual({
			code: 'not_found',
			requestId: 'backend-request'
		});
	});
});
