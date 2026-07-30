import { describe, expect, it, vi } from 'vitest';

vi.mock(import('./config'), () => ({
	BACKEND_URL: 'http://backend.test',
	FRONTEND_SERVICE_SECRET: 'frontend-service-secret-with-32-bytes'
}));

import { backendFetch, backendServiceFetch, InvalidSessionError } from './backend';
import {
	backendErrorBody,
	backendFailure,
	backendOperation,
	backendResponseError,
	createBackendClient
} from './backend-client';
import { getCourses, postCoursesCourseIdCodeQuestions } from './generated/backend-api';
import { createFrontendSession } from '$lib/auth/session.server';
import { testCookies, testFetch, testRequestContext } from './test-fixtures';

const requestContext = testRequestContext();

describe('backendFetch', () => {
	it('coalesces identical in-flight authenticated reads', async () => {
		let release!: () => void;
		const pending = new Promise<void>((resolve) => (release = resolve));
		const fetch = testFetch(async () => {
			await pending;
			return Response.json({ value: 1 });
		});
		const context = {
			fetch,
			cookies: testCookies('session-id'),
			...testRequestContext()
		};

		const first = backendFetch(context, '/courses');
		const second = backendFetch(context, '/courses');
		release();

		expect(await first.then((response) => response.json())).toEqual({ value: 1 });
		expect(await second.then((response) => response.json())).toEqual({ value: 1 });
		expect(fetch).toHaveBeenCalledOnce();
	});

	it('coalesces identical reads through the generated client', async () => {
		let release!: () => void;
		const pending = new Promise<void>((resolve) => (release = resolve));
		const fetch = testFetch(async () => {
			await pending;
			return Response.json({ aplusUrl: 'https://plus.example', courses: [] });
		});
		const client = createBackendClient({
			fetch,
			cookies: testCookies('session-id'),
			...testRequestContext()
		});

		const first = backendOperation(getCourses({ client }));
		const second = backendOperation(getCourses({ client }));
		release();

		expect((await first).response.ok).toBe(true);
		expect((await second).response.ok).toBe(true);
		expect(fetch).toHaveBeenCalledOnce();
	});

	it('does not coalesce submission content or caller-scoped reads', async () => {
		const fetch = testFetch(async () => Response.json({ value: 1 }));
		const context = {
			fetch,
			cookies: testCookies('session-id'),
			...testRequestContext()
		};
		const caller = new AbortController();

		await Promise.all([
			backendFetch(context, '/courses/1/submissions/2/content'),
			backendFetch(context, '/courses/1/submissions/2/content'),
			backendFetch(context, '/courses', { signal: caller.signal }),
			backendFetch(context, '/courses', { signal: caller.signal })
		]);

		expect(fetch).toHaveBeenCalledTimes(4);
	});

	it('accepts only the owned backend error contract', () => {
		expect(backendErrorBody({ error: 'unexpected_shape' }, 400)).toEqual({
			code: 'http_400',
			requestId: undefined
		});
	});

	it('preserves request and field details from the owned backend error contract', () => {
		expect(
			backendErrorBody(
				{
					code: 'invalid_settings',
					detail: 'Settings are invalid',
					requestId: 'request-7',
					fieldErrors: { slug: ['Must be unique'] }
				},
				400
			)
		).toEqual({
			code: 'invalid_settings',
			detail: 'Settings are invalid',
			requestId: 'request-7',
			fieldErrors: { slug: ['Must be unique'] }
		});
	});

	it('rejects malformed backend request IDs and keeps a valid transport fallback', () => {
		expect(
			backendErrorBody(
				{ code: 'backend_failure', requestId: 'line\nbreak' },
				502,
				'transport-request'
			)
		).toEqual({
			code: 'backend_failure',
			requestId: 'transport-request',
			detail: undefined,
			fieldErrors: undefined
		});
	});

	it('maps a successful response without generated data to a gateway contract failure', () => {
		const response = Response.json(null, {
			headers: { 'x-request-id': 'backend-request' }
		});
		expect(backendResponseError(undefined, response)).toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response', requestId: 'backend-request' }
		});
		expect(backendFailure(undefined, response)).toEqual({
			status: 502,
			code: 'invalid_backend_response',
			requestId: 'backend-request'
		});
	});

	it('atomically replaces the current session during credential exchange', async () => {
		vi.spyOn(Date, 'now').mockReturnValue(1_000);
		let receivedInit: RequestInit | undefined;
		await createFrontendSession(
			{
				fetch: testFetch(async (_input, init) => {
					receivedInit = init;
					return Response.json({
						sessionId: 'a'.repeat(43),
						expiresAtMillis: 2_000
					});
				}),
				cookies: testCookies('current-session'),
				requestId: 'signin-1',
				signal: requestContext.signal
			},
			'aplus-token'
		);

		const headers = new Headers(receivedInit?.headers);
		expect(await new Response(receivedInit?.body).json()).toEqual({
			token: 'aplus-token',
			replacedSessionId: 'current-session'
		});
		expect(headers.get('x-request-id')).toBe('signin-1');
	});

	it.each([
		['identifier', { sessionId: 'short', expiresAtMillis: 2_000 }],
		['expiry', { sessionId: 'a'.repeat(43), expiresAtMillis: 999 }],
		['lifetime', { sessionId: 'a'.repeat(43), expiresAtMillis: 400 * 24 * 60 * 60 * 1000 }]
	] as const)('rejects a session exchange with an invalid %s', async (_kind, body) => {
		vi.spyOn(Date, 'now').mockReturnValue(1_000);
		await expect(
			createFrontendSession(
				{
					fetch: testFetch(async () => Response.json(body)),
					cookies: testCookies(),
					...requestContext
				},
				'aplus-token'
			)
		).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response' }
		});
	});

	it('rejects a malformed session exchange response with its request id', async () => {
		await expect(
			createFrontendSession(
				{
					fetch: testFetch(async () =>
						Response.json(
							{ sessionId: 7, expiresAtMillis: 'never' },
							{ headers: { 'x-request-id': 'exchange-2' } }
						)
					),
					cookies: testCookies(),
					...requestContext
				},
				'aplus-token'
			)
		).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response', requestId: 'exchange-2' }
		});
	});

	it('deletes a rejected session', async () => {
		const cookieStore = testCookies('rejected');
		const request = backendFetch(
			{
				fetch: testFetch(async () => Response.json({ code: 'invalid_session' }, { status: 401 })),
				cookies: cookieStore,
				...requestContext
			},
			'/session'
		);

		await expect(request).rejects.toBeInstanceOf(InvalidSessionError);
		expect(cookieStore.delete).toHaveBeenCalledExactlyOnceWith('hanami_session', { path: '/' });
	});

	it('returns a typed invalid-session error when the response cookie cannot be changed', async () => {
		const cookieStore = testCookies('rejected');
		const request = backendFetch(
			{
				fetch: testFetch(async () => Response.json({ code: 'invalid_session' }, { status: 401 })),
				cookies: cookieStore,
				...requestContext,
				canClearSessionCookie: false
			},
			'/session'
		);

		await expect(request).rejects.toBeInstanceOf(InvalidSessionError);
		expect(cookieStore.delete).not.toHaveBeenCalled();
	});

	it('preserves the session when the frontend service credential is rejected', async () => {
		const cookieStore = testCookies('still-valid');
		const response = await backendFetch(
			{
				fetch: testFetch(async () =>
					Response.json({ code: 'invalid_frontend_service' }, { status: 401 })
				),
				cookies: cookieStore,
				...requestContext
			},
			'/session'
		);

		expect(response.status).toBe(401);
		expect(cookieStore.delete).not.toHaveBeenCalled();
	});

	it('does not decode invalid-session errors from deceptive content types', async () => {
		const cookieStore = testCookies('still-valid');
		const response = await backendFetch(
			{
				fetch: testFetch(
					async () =>
						new Response(JSON.stringify({ code: 'invalid_session' }), {
							status: 401,
							headers: { 'Content-Type': 'application/jsonp' }
						})
				),
				cookies: cookieStore,
				...requestContext
			},
			'/session'
		);

		expect(response.status).toBe(401);
		expect(cookieStore.delete).not.toHaveBeenCalled();
	});

	it('does not forward ambient credentials through service-only operations', async () => {
		let receivedInit: RequestInit | undefined;
		await backendServiceFetch(
			{
				fetch: testFetch(async (_input, init) => {
					receivedInit = init;
					return Response.json({ ok: true });
				}),
				...requestContext
			},
			'/courses/all',
			{
				headers: {
					Authorization: 'Bearer browser-credential',
					Cookie: 'hanami_session=browser-session'
				}
			}
		);

		const headers = new Headers(receivedInit?.headers);
		expect(headers.has('authorization')).toBe(false);
		expect(headers.has('cookie')).toBe(false);
		expect(receivedInit?.credentials).toBe('omit');
	});

	it('preserves headers supplied as a Headers instance', async () => {
		let receivedInit: RequestInit | undefined;
		const requestFetch = vi.fn(async (_input: RequestInfo | URL, init?: RequestInit) => {
			receivedInit = init;
			return Response.json({ ok: true });
		});
		await backendFetch(
			{
				fetch: testFetch(requestFetch),
				cookies: testCookies('session-id'),
				...requestContext
			},
			'/courses/1/settings',
			{
				method: 'PATCH',
				headers: new Headers({
					'Content-Type': 'application/json',
					'If-Match': '"7"'
				}),
				body: '{}'
			}
		);

		const headers = new Headers(receivedInit?.headers);
		expect(headers.get('content-type')).toBe('application/json');
		expect(headers.get('if-match')).toBe('"7"');
		expect(headers.get('authorization')).toBe('Bearer session-id');
		expect(headers.get('x-hanami-frontend-secret')).toBe('frontend-service-secret-with-32-bytes');
		expect(receivedInit?.credentials).toBe('omit');
	});

	it('replaces an unsafe request ID before forwarding it', async () => {
		let receivedInit: RequestInit | undefined;
		await backendFetch(
			{
				fetch: testFetch(async (_input, init) => {
					receivedInit = init;
					return Response.json({ ok: true });
				}),
				cookies: testCookies('session-id'),
				...requestContext,
				requestId: 'line\nbreak'
			},
			'/courses'
		);

		expect(new Headers(receivedInit?.headers).get('x-request-id')).toMatch(/^[0-9a-f-]{36}$/);
	});

	it('rejects a request body without an explicit content type', async () => {
		const requestFetch = vi.fn(async () => Response.json({ ok: true }));
		await expect(
			backendFetch(
				{
					fetch: testFetch(requestFetch),
					cookies: testCookies('session-id'),
					...requestContext
				},
				'/courses/1/settings',
				{ method: 'PATCH', body: '{}' }
			)
		).rejects.toThrow('Backend request bodies require a Content-Type header');
		expect(requestFetch).not.toHaveBeenCalled();
	});

	it('allows FormData so fetch can add the multipart boundary', async () => {
		let forwardedRequest: Request | undefined;
		const body = new FormData();
		body.set('title', 'Pointer question');
		body.append('files', new File(['int main() {}'], 'main.cpp'));

		await backendFetch(
			{
				fetch: testFetch(async (input, init) => {
					forwardedRequest = new Request(input, init);
					return Response.json({ ok: true });
				}),
				cookies: testCookies('session-id'),
				...requestContext
			},
			'/courses/1/code-questions',
			{ method: 'POST', body }
		);

		expect(forwardedRequest?.headers.get('content-type')).toMatch(
			/^multipart\/form-data; boundary=/
		);
		expect(await forwardedRequest?.formData()).toEqual(expect.any(FormData));
	});

	it('preserves generated multipart fields and filenames', async () => {
		let forwardedRequest: Request | undefined;
		const client = createBackendClient({
			fetch: testFetch(async (input, init) => {
				forwardedRequest = new Request(input, init);
				return Response.json({ id: 'Request0001', updatedAtMillis: 1 });
			}),
			cookies: testCookies('session-id'),
			...requestContext
		});
		const result = await backendOperation(
			postCoursesCourseIdCodeQuestions({
				client,
				path: { courseId: 1 },
				body: {
					title: 'Pointer question',
					retentionDays: 7,
					files: [new File(['int main() {}'], 'main.cpp', { type: 'text/plain' })]
				}
			})
		);

		if (!forwardedRequest) throw new Error('Backend request was not forwarded');
		const body = await forwardedRequest.formData();
		expect(body.get('title')).toBe('Pointer question');
		expect(body.get('retentionDays')).toBe('7');
		const uploadedFile = body.get('files');
		expect(uploadedFile).toBeInstanceOf(File);
		expect((uploadedFile as File).name).toBe('main.cpp');
		expect(result.data).toEqual({ id: 'Request0001', updatedAtMillis: 1 });
	});

	it('preserves a feature-specific accept header', async () => {
		let receivedInit: RequestInit | undefined;
		const requestFetch = vi.fn(async (_input: RequestInfo | URL, init?: RequestInit) => {
			receivedInit = init;
			return new Response('id;name', {
				headers: { 'Content-Type': 'text/csv' }
			});
		});
		await backendFetch(
			{
				fetch: testFetch(requestFetch),
				cookies: testCookies('session-id'),
				...requestContext
			},
			'/courses/1/settings/graders.csv',
			{ headers: new Headers({ Accept: 'text/csv' }) }
		);

		expect(new Headers(receivedInit?.headers).get('accept')).toBe('text/csv');
	});

	it('rejects an already-prefixed transport path', async () => {
		await expect(
			backendFetch(
				{
					fetch: testFetch(async () => Response.json({})),
					cookies: testCookies('session-id'),
					...requestContext
				},
				'/internal/frontend/session'
			)
		).rejects.toThrow('Backend path must be relative to the frontend API boundary');
	});

	it.each([
		'/../session',
		'/courses/1/./settings',
		'/courses/%2e%2e/session',
		'/courses/%2E%2E/session',
		'/courses/%2fadmin',
		'/courses/%5cadmin',
		'//attacker.example/session',
		'https://attacker.example/session',
		'/session#fragment',
		'/session\\admin',
		'/session/%'
	])('rejects unsafe operation path %s before dispatch', async (path) => {
		const requestFetch = vi.fn(async () => Response.json({}));
		await expect(
			backendFetch(
				{
					fetch: testFetch(requestFetch),
					cookies: testCookies('session-id'),
					...requestContext
				},
				path
			)
		).rejects.toBeInstanceOf(TypeError);
		expect(requestFetch).not.toHaveBeenCalled();
	});

	it('preserves generated query parameters inside the frontend boundary', async () => {
		let requested = '';
		await backendFetch(
			{
				fetch: testFetch(async (input) => {
					requested = String(input);
					return Response.json({ ok: true });
				}),
				cookies: testCookies('session-id'),
				...requestContext
			},
			'/courses/1/students?q=ada%20lovelace'
		);
		expect(requested).toBe(
			'http://backend.test/internal/frontend/courses/1/students?q=ada%20lovelace'
		);
	});

	it('rejects an unexpected successful content type', async () => {
		const request = backendFetch(
			{
				fetch: testFetch(
					async () =>
						new Response('<html lang="en"></html>', {
							headers: { 'Content-Type': 'text/html' }
						})
				),
				cookies: testCookies('session-id'),
				...requestContext
			},
			'/session'
		);

		await expect(request).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_content_type' }
		});
	});

	it.each(['text/application/json', 'application/jsonp', 'application/json-extra'])(
		'rejects the deceptive JSON content type %s',
		async (contentType) => {
			const request = backendFetch(
				{
					fetch: testFetch(
						async () => new Response('{}', { headers: { 'Content-Type': contentType } })
					),
					cookies: testCookies('session-id'),
					...requestContext
				},
				'/session'
			);

			await expect(request).rejects.toMatchObject({
				status: 502,
				body: { code: 'invalid_backend_content_type' }
			});
		}
	);

	it('rejects backend redirects without following them', async () => {
		const cancel = vi.fn(async () => undefined);
		const redirectResponse = new Response(null, {
			status: 302,
			headers: { Location: 'https://attacker.test' }
		});
		Object.defineProperty(redirectResponse, 'body', { value: { cancel } });
		const request = backendFetch(
			{
				fetch: testFetch(async () => redirectResponse),
				cookies: testCookies('session-id'),
				...requestContext
			},
			'/courses'
		);

		await expect(request).rejects.toMatchObject({
			status: 502,
			body: { code: 'backend_redirect_rejected' }
		});
		expect(cancel).toHaveBeenCalledOnce();
	});

	it('uses deadlines based on operation semantics', async () => {
		const timeout = vi
			.spyOn(AbortSignal, 'timeout')
			.mockImplementation(() => new AbortController().signal);
		const response = () => Response.json({ ok: true });
		const context = {
			fetch: testFetch(async () => response()),
			cookies: testCookies('session-id'),
			...requestContext
		};

		await backendFetch(context, '/session');
		await backendFetch(context, '/courses');
		await backendFetch(context, '/courses/1/settings', {
			method: 'PATCH',
			headers: { 'Content-Type': 'application/json' },
			body: '{}'
		});
		await backendFetch(context, '/courses/1/submissions/2/content');

		expect(timeout.mock.calls.map(([milliseconds]) => milliseconds)).toEqual([
			15_000, 30_000, 60_000, 120_000
		]);
		timeout.mockRestore();
	});

	it('aborts a request when its deadline expires', async () => {
		const request = backendFetch(
			{
				fetch: testFetch(
					async (_input, init) =>
						await new Promise<Response>((_resolve, reject) => {
							init?.signal?.addEventListener('abort', () => reject(init.signal?.reason), {
								once: true
							});
						})
				),
				cookies: testCookies('session-id'),
				...requestContext
			},
			'/courses',
			{ timeoutMs: 5 }
		);

		await expect(request).rejects.toMatchObject({ name: 'TimeoutError' });
	});

	it('propagates caller cancellation', async () => {
		const controller = new AbortController();
		const reason = new Error('request cancelled');
		const request = backendFetch(
			{
				fetch: testFetch(
					async (_input, init) =>
						await new Promise<Response>((_resolve, reject) => {
							init?.signal?.addEventListener('abort', () => reject(init.signal?.reason), {
								once: true
							});
						})
				),
				cookies: testCookies('session-id'),
				...requestContext,
				signal: controller.signal
			},
			'/courses'
		);
		controller.abort(reason);

		await expect(request).rejects.toBe(reason);
	});

	it('propagates request cancellation through the generated client', async () => {
		const controller = new AbortController();
		const reason = new Error('navigation cancelled');
		const client = createBackendClient({
			fetch: testFetch(
				async (_input, init) =>
					await new Promise<Response>((_resolve, reject) => {
						init?.signal?.throwIfAborted();
						init?.signal?.addEventListener('abort', () => reject(init.signal?.reason), {
							once: true
						});
					})
			),
			cookies: testCookies('session-id'),
			...requestContext,
			signal: controller.signal
		});
		const request = backendOperation(getCourses({ client }));
		controller.abort(reason);

		await expect(request).rejects.toBe(reason);
	});

	it('propagates an operation-scoped signal through the generated client', async () => {
		const operation = new AbortController();
		const reason = new Error('operation cancelled');
		const client = createBackendClient({
			fetch: testFetch(
				async (_input, init) =>
					await new Promise<Response>((_resolve, reject) => {
						init?.signal?.throwIfAborted();
						init?.signal?.addEventListener('abort', () => reject(init.signal?.reason), {
							once: true
						});
					})
			),
			cookies: testCookies('session-id'),
			...requestContext
		});
		const request = backendOperation(getCourses({ client, signal: operation.signal }));
		operation.abort(reason);

		await expect(request).rejects.toBe(reason);
	});

	it('enforces the default JSON response limit from declared length', async () => {
		const request = backendFetch(
			{
				fetch: testFetch(
					async () =>
						new Response('{}', {
							headers: {
								'Content-Type': 'application/json',
								'Content-Length': String(2 * 1024 * 1024 + 1)
							}
						})
				),
				cookies: testCookies('session-id'),
				...requestContext
			},
			'/courses'
		);

		await expect(request).rejects.toMatchObject({
			status: 502,
			body: { code: 'backend_response_too_large' }
		});
	});

	it('enforces the diagnostic error response limit from declared length', async () => {
		const request = backendFetch(
			{
				fetch: testFetch(
					async () =>
						new Response('{}', {
							status: 500,
							headers: {
								'Content-Type': 'application/json',
								'Content-Length': String(4 * 1024 + 1)
							}
						})
				),
				cookies: testCookies('session-id'),
				...requestContext
			},
			'/courses'
		);

		await expect(request).rejects.toMatchObject({
			status: 502,
			body: { code: 'backend_response_too_large' }
		});
	});

	it('bounds diagnostic errors for streaming operations', async () => {
		const request = backendFetch(
			{
				fetch: testFetch(
					async () =>
						new Response('{}', {
							status: 502,
							headers: {
								'Content-Type': 'application/json',
								'Content-Length': String(4 * 1024 + 1)
							}
						})
				),
				cookies: testCookies('session-id'),
				...requestContext
			},
			'/courses/1/submissions/2/archive',
			{ streamResponse: true }
		);

		await expect(request).rejects.toMatchObject({
			status: 502,
			body: { code: 'backend_response_too_large' }
		});
	});

	it('rejects chunked responses beyond the configured limit', async () => {
		const response = new Response(
			new ReadableStream({
				start(controller) {
					controller.enqueue(new TextEncoder().encode('1234'));
					controller.enqueue(new TextEncoder().encode('5678'));
					controller.close();
				}
			}),
			{ headers: { 'Content-Type': 'application/json' } }
		);
		const request = backendFetch(
			{
				fetch: testFetch(async () => response),
				cookies: testCookies('session-id'),
				...requestContext
			},
			'/session',
			{ responseLimitBytes: 4 }
		);

		await expect(request).rejects.toMatchObject({
			status: 502,
			body: { code: 'backend_response_too_large' }
		});
	});
});
