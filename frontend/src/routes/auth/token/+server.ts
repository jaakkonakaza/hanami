import { json, type RequestEvent } from '@sveltejs/kit';
import { cookieSecure } from '$lib/server/config';
import {
	BackendRequestError,
	clearFrontendSessionCookie,
	InvalidSessionError,
	setFrontendSessionCookie
} from '$lib/server/backend';
import { consumeSigninRedirect } from '$lib/auth/signin.server';
import { createFrontendSession, revokeSession } from '$lib/auth/session.server';
import { readBoundedJson, RequestBodyTooLargeError } from '$lib/server/request-body';
import { requestIdOrCreate, safeRequestId } from '$lib/http/request-id';

const TOKEN_REQUEST_LIMIT_BYTES = 16 * 1024;
const LOGOUT_REVOCATION_TIMEOUT_MS = 5_000;
type TokenRouteEvent = Pick<RequestEvent, 'cookies' | 'fetch' | 'request' | 'url'>;

export async function POST({ request, cookies, fetch, url }: TokenRouteEvent) {
	const requestId = requestIdOrCreate(request.headers.get('x-request-id'));
	if (
		request.headers.get('content-type')?.split(';', 1)[0].trim().toLowerCase() !==
		'application/json'
	) {
		return json({ ok: false, code: 'unsupported_media_type', requestId }, { status: 415 });
	}
	let body: unknown;
	try {
		body = await readBoundedJson(request, TOKEN_REQUEST_LIMIT_BYTES);
	} catch (error) {
		if (error instanceof RequestBodyTooLargeError) {
			return json({ ok: false, code: 'payload_too_large', requestId }, { status: 413 });
		}
		throw error;
	}
	const token =
		typeof body === 'object' && body !== null && 'token' in body && typeof body.token === 'string'
			? body.token.trim()
			: '';
	if (!token) return json({ ok: false, code: 'invalid_request', requestId }, { status: 400 });

	let session;
	try {
		session = await createFrontendSession(
			{
				fetch,
				cookies,
				requestId,
				signal: request.signal
			},
			token
		);
	} catch (error) {
		if (error instanceof BackendRequestError) {
			const invalidCredential = error.status === 401 && error.body.code === 'invalid_token';
			return json(
				{
					ok: false,
					code: invalidCredential ? 'invalid_token' : 'sign_in_unavailable',
					requestId: error.body.requestId ?? requestId
				},
				{ status: invalidCredential ? 401 : 503 }
			);
		}
		if (request.signal.aborted) throw error;
		return json({ ok: false, code: 'sign_in_unavailable', requestId }, { status: 503 });
	}
	setFrontendSessionCookie(cookies, session.sessionId, cookieSecure(url), session.expiresAtMillis);
	const redirect = consumeSigninRedirect(cookies);
	return json(redirect ? { ok: true, redirect } : { ok: true });
}

export async function DELETE({ request, cookies, fetch, url }: TokenRouteEvent) {
	const requestId = requestIdOrCreate(request.headers.get('x-request-id'));
	try {
		if (cookies.get('hanami_session')) {
			await revokeSession({
				fetch,
				cookies,
				requestId,
				signal: AbortSignal.timeout(LOGOUT_REVOCATION_TIMEOUT_MS),
				canClearSessionCookie: false
			});
		}
	} catch (error) {
		if (!(error instanceof InvalidSessionError)) {
			const backendRequestId =
				error instanceof BackendRequestError ? safeRequestId(error.body.requestId) : undefined;
			return json(
				{
					ok: false,
					code: 'sign_out_incomplete',
					requestId: backendRequestId ?? requestId
				},
				{ status: 503 }
			);
		}
	} finally {
		clearFrontendSessionCookie(cookies, cookieSecure(url));
	}
	return json({ ok: true });
}
