import { describe, expect, it, vi } from 'vitest';
import { testCookies } from '$lib/server/test-fixtures';

vi.mock(import('$lib/server/config'), () => ({
	BACKEND_URL: 'http://backend.test',
	FRONTEND_SERVICE_SECRET: 'frontend-service-secret-with-32-bytes',
	LTI_ALLOW_WEAK_SECRET: true,
	LTI_CONSUMER_KEY: 'hanami',
	LTI_CONSUMER_SECRET: 'shared-secret',
	LTI_LAUNCH_URL: 'http://localhost:3000/lti/launch',
	cookieSecure: (url: URL) => url.protocol === 'https:'
}));

import {
	handleLtiLaunch,
	parseOauthTimestamp,
	pctEncode,
	signatureBaseString,
	verifyOauth1Signature
} from './lti.server';

const SECRET = 'shared-secret';
const LAUNCH_URL = 'http://localhost:3000/lti/launch';
const BASE_STRING =
	'POST&http%3A%2F%2Flocalhost%3A3000%2Flti%2Flaunch&' +
	'custom_context_api_id%3D1%26custom_user_api_token%3Ddeadbeef%26' +
	'lti_message_type%3Dbasic-lti-launch-request%26oauth_consumer_key%3Dhanami%26' +
	'oauth_nonce%3Dabc123%26oauth_signature_method%3DHMAC-SHA1%26' +
	'oauth_timestamp%3D1700000000%26oauth_version%3D1.0';
// Generated independently with OpenSSL from BASE_STRING and the OAuth signing
// key `shared-secret&`. The verifier cannot make its own expected signature.
const SIGNATURE = 'pWTfsiLCP3e+joufhKJmExiiKbI=';

const baseParams = () => ({
	oauth_consumer_key: 'hanami',
	oauth_signature_method: 'HMAC-SHA1',
	oauth_version: '1.0',
	oauth_nonce: 'abc123',
	oauth_timestamp: '1700000000',
	lti_message_type: 'basic-lti-launch-request',
	custom_user_api_token: 'deadbeef',
	custom_context_api_id: '1'
});

describe('pctEncode', () => {
	it('uses OAuth 1.0 percent encoding', () => {
		expect(pctEncode("a!b'c(d)e*f")).toBe('a%21b%27c%28d%29e%2Af');
		expect(pctEncode('a b')).toBe('a%20b');
	});
});

describe('signatureBaseString', () => {
	it('matches an independently fixed launch vector', () => {
		expect(
			signatureBaseString('POST', LAUNCH_URL, {
				...baseParams(),
				oauth_signature: 'excluded'
			})
		).toBe(BASE_STRING);
	});
});

describe('verifyOauth1Signature', () => {
	it('accepts the fixed vector and rejects altered inputs', () => {
		const signed = { ...baseParams(), oauth_signature: SIGNATURE };
		expect(verifyOauth1Signature('POST', LAUNCH_URL, signed, SECRET)).toBe(true);
		expect(
			verifyOauth1Signature(
				'POST',
				LAUNCH_URL,
				{ ...signed, custom_user_api_token: 'stolen' },
				SECRET
			)
		).toBe(false);
		expect(verifyOauth1Signature('POST', LAUNCH_URL, signed, 'other-secret')).toBe(false);
		expect(verifyOauth1Signature('POST', 'http://evil.test/lti/launch', signed, SECRET)).toBe(
			false
		);
		expect(verifyOauth1Signature('POST', LAUNCH_URL, baseParams(), SECRET)).toBe(false);
	});
});

describe('parseOauthTimestamp', () => {
	it('accepts only canonical positive safe integers', () => {
		expect(parseOauthTimestamp('1700000000')).toBe(1700000000);
		for (const value of [
			'',
			'0',
			'-1',
			'+1',
			'01',
			'1.0',
			'1e3',
			' 1',
			'1 ',
			String(Number.MAX_SAFE_INTEGER + 1)
		]) {
			expect(parseOauthTimestamp(value)).toBeNull();
		}
	});
});

describe('handleLtiLaunch', () => {
	it('validates the token and creates the signed-in session', async () => {
		const now = vi.spyOn(Date, 'now').mockReturnValue(1700000000_000);
		const requests: Array<{ input: RequestInfo | URL; init: RequestInit | undefined }> = [];
		const fetch = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
			requests.push({ input, init });
			if (String(input).endsWith('/internal/frontend/lti/nonces')) {
				return new Response(null, { status: 204 });
			}
			return Response.json({ sessionId: 'a'.repeat(43), expiresAtMillis: 1707776000000 });
		});
		const cookies = testCookies();
		const request = new Request(LAUNCH_URL, {
			method: 'POST',
			body: new URLSearchParams({ ...baseParams(), oauth_signature: SIGNATURE })
		});

		const response = await handleLtiLaunch({
			request,
			url: new URL(LAUNCH_URL),
			fetch,
			cookies
		});

		expect(fetch).toHaveBeenCalledTimes(2);
		expect(requests[0].input).toBe('http://backend.test/internal/frontend/lti/nonces');
		expect(JSON.parse(await new Response(requests[0].init?.body).text())).toEqual({
			consumerKey: 'hanami',
			nonce: 'abc123',
			timestampSeconds: 1700000000
		});
		expect(requests[1].input).toBe('http://backend.test/internal/frontend/sessions');
		expect(await new Response(requests[1].init?.body).json()).toEqual({
			token: 'deadbeef',
			replacedSessionId: null
		});
		expect(response.status).toBe(303);
		expect(response.headers.get('location')).toBe('/signin/complete?context=1');
		expect(cookies.set).toHaveBeenCalledExactlyOnceWith(
			'hanami_session',
			'a'.repeat(43),
			expect.objectContaining({ httpOnly: true, sameSite: 'lax', path: '/' })
		);
		now.mockRestore();
	});

	it('rejects a replay before exchanging the A+ token', async () => {
		const fetch = vi.fn(async () => Response.json({ code: 'lti_nonce_replayed' }, { status: 409 }));
		const request = new Request(LAUNCH_URL, {
			method: 'POST',
			body: new URLSearchParams({ ...baseParams(), oauth_signature: SIGNATURE })
		});

		const response = await handleLtiLaunch({
			request,
			url: new URL(LAUNCH_URL),
			fetch,
			cookies: testCookies()
		});

		expect(fetch).toHaveBeenCalledOnce();
		expect(response.headers.get('location')).toBe('/?lti_error=nonce');
	});

	it.each([
		['token rejection', 401, { code: 'invalid_token' }, 'token'],
		['disabled session creation', 503, { code: 'session_creation_disabled' }, 'unavailable']
	] as const)('maps %s to the correct browser error', async (_failure, status, body, reason) => {
		const fetch = vi.fn(async (input: RequestInfo | URL) => {
			if (String(input).endsWith('/internal/frontend/lti/nonces')) {
				return new Response(null, { status: 204 });
			}
			return Response.json(body, { status });
		});
		const request = new Request(LAUNCH_URL, {
			method: 'POST',
			body: new URLSearchParams({ ...baseParams(), oauth_signature: SIGNATURE })
		});

		const response = await handleLtiLaunch({
			request,
			url: new URL(LAUNCH_URL),
			fetch,
			cookies: testCookies()
		});

		const location = response.headers.get('location');
		expect(location).toContain(`lti_error=${reason}`);
		if (reason === 'unavailable') expect(location).toContain('request_id=');
	});

	it('propagates caller cancellation during nonce registration', async () => {
		const controller = new AbortController();
		const fetch = vi.fn(async () => {
			controller.abort(new Error('navigation cancelled'));
			throw controller.signal.reason;
		});
		const request = new Request(LAUNCH_URL, {
			method: 'POST',
			body: new URLSearchParams({ ...baseParams(), oauth_signature: SIGNATURE }),
			signal: controller.signal
		});

		await expect(
			handleLtiLaunch({ request, url: new URL(LAUNCH_URL), fetch, cookies: testCookies() })
		).rejects.toThrow('navigation cancelled');
	});

	it.each([
		['wrong method', new Request(LAUNCH_URL), 'malformed'],
		[
			'wrong content type',
			new Request(LAUNCH_URL, { method: 'POST', body: 'oauth_nonce=n' }),
			'malformed'
		],
		[
			'duplicate field',
			new Request(LAUNCH_URL, {
				method: 'POST',
				body:
					new URLSearchParams({ ...baseParams(), oauth_signature: SIGNATURE }) +
					'&oauth_nonce=other',
				headers: { 'content-type': 'application/x-www-form-urlencoded' }
			}),
			'malformed'
		],
		[
			'unsupported signature method',
			new Request(LAUNCH_URL, {
				method: 'POST',
				body: new URLSearchParams({
					...baseParams(),
					oauth_signature_method: 'RSA-SHA1',
					oauth_signature: SIGNATURE
				})
			}),
			'sigmethod'
		],
		[
			'missing nonce',
			new Request(LAUNCH_URL, {
				method: 'POST',
				body: new URLSearchParams({ ...baseParams(), oauth_nonce: '', oauth_signature: SIGNATURE })
			}),
			'malformed'
		],
		[
			'unsupported LTI version',
			new Request(LAUNCH_URL, {
				method: 'POST',
				body: new URLSearchParams({
					...baseParams(),
					oauth_version: '2.0',
					oauth_signature: SIGNATURE
				})
			}),
			'malformed'
		],
		[
			'unsupported message type',
			new Request(LAUNCH_URL, {
				method: 'POST',
				body: new URLSearchParams({
					...baseParams(),
					lti_message_type: 'other',
					oauth_signature: SIGNATURE
				})
			}),
			'malformed'
		],
		[
			'oversized chunked body',
			new Request(LAUNCH_URL, {
				method: 'POST',
				body: new ReadableStream({
					start(controller) {
						controller.enqueue(new TextEncoder().encode(`value=${'x'.repeat(65 * 1024)}`));
						controller.close();
					}
				}),
				headers: { 'content-type': 'application/x-www-form-urlencoded' },
				duplex: 'half'
			} as RequestInit),
			'malformed'
		],
		[
			'oversized body with a dishonest content length',
			new Request(LAUNCH_URL, {
				method: 'POST',
				body: `value=${'x'.repeat(65 * 1024)}`,
				headers: {
					'content-type': 'application/x-www-form-urlencoded',
					'content-length': '1'
				}
			}),
			'malformed'
		]
	] as const)('rejects %s before calling Ktor', async (_name, request, reason) => {
		const fetch = vi.fn();
		const response = await handleLtiLaunch({
			request,
			url: new URL(LAUNCH_URL),
			fetch,
			cookies: testCookies()
		});

		expect(fetch).not.toHaveBeenCalled();
		expect(response.headers.get('location')).toBe(`/?lti_error=${reason}`);
	});
});
