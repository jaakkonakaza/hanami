import { describe, expect, it, vi } from 'vitest';
import { getSession, revokeSession } from './frontend-session.server';
import { testCookies, testFetch, testRequestContext } from '$lib/server/test-fixtures';

describe('getSession', () => {
	it('loads identity and preferences in one backend request', async () => {
		const fetch = testFetch(async () =>
			Response.json({
				userId: 10,
				username: 'teacher',
				fullName: 'Test Teacher',
				email: 'teacher@example.test',
				preferences: {
					locale: 'fi',
					themeMode: null,
					codeThemeMode: null,
					lightCodeTheme: null,
					darkCodeTheme: null,
					filters: {},
					updatedAtMillis: null
				}
			})
		);

		const session = await getSession({
			fetch,
			cookies: testCookies('token'),
			...testRequestContext()
		});

		expect(fetch).toHaveBeenCalledOnce();
		expect(session?.me.userId).toBe(10);
		expect(session?.me.email).toBe('teacher@example.test');
		expect(session?.preferences.locale).toBe('fi');
		expect(session?.preferences.filters).toEqual({});
		expect(session?.preferences.themeMode).toBeNull();
	});

	it('returns no session when the token is missing or rejected', async () => {
		const deleteRejectedToken = vi.fn();
		const missing = await getSession({
			fetch: testFetch(async () => {
				throw new Error('fetch must not run without a session');
			}),
			cookies: testCookies(),
			...testRequestContext()
		});
		const rejected = await getSession({
			fetch: testFetch(async () => Response.json({ code: 'invalid_session' }, { status: 401 })),
			cookies: {
				...testCookies('bad-token'),
				delete: deleteRejectedToken
			},
			...testRequestContext()
		});

		expect(missing).toBeNull();
		expect(rejected).toBeNull();
		expect(deleteRejectedToken).toHaveBeenCalledExactlyOnceWith('hanami_session', { path: '/' });
	});

	it('propagates backend, network, and response-shape failures', async () => {
		const context = (fetch: typeof globalThis.fetch) => ({
			fetch,
			cookies: testCookies('token'),
			...testRequestContext()
		});

		await expect(
			getSession(
				context(
					testFetch(async () =>
						Response.json(
							{
								code: 'service_unavailable',
								detail: 'unavailable',
								requestId: 'session-request'
							},
							{ status: 503 }
						)
					)
				)
			)
		).rejects.toThrow('unavailable');
		await expect(
			getSession(
				context(
					testFetch(async () => {
						throw new Error('network down');
					})
				)
			)
		).rejects.toThrow('network down');
		await expect(
			getSession(
				context(
					testFetch(async () => Response.json({ userId: 'teacher', username: 10, preferences: {} }))
				)
			)
		).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response' }
		});
	});
});

describe('revokeSession', () => {
	it('accepts an empty successful response', async () => {
		const fetch = testFetch(async () => new Response(null, { status: 204 }));

		await expect(
			revokeSession({ fetch, cookies: testCookies('token'), ...testRequestContext() })
		).resolves.toBeUndefined();
	});

	it('rejects backend error responses', async () => {
		const fetch = testFetch(async () =>
			Response.json(
				{ code: 'service_unavailable', detail: 'Session revocation is unavailable' },
				{ status: 503 }
			)
		);

		await expect(
			revokeSession({ fetch, cookies: testCookies('token'), ...testRequestContext() })
		).rejects.toMatchObject({
			status: 503,
			body: { code: 'service_unavailable', detail: 'Session revocation is unavailable' }
		});
	});
});
