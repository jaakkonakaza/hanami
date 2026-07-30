import crypto from 'node:crypto';
import type { RequestEvent } from '@sveltejs/kit';
import {
	LTI_CONSUMER_KEY,
	LTI_CONSUMER_SECRET,
	LTI_LAUNCH_URL,
	cookieSecure
} from '$lib/server/config';
import { BackendRequestError, setFrontendSessionCookie } from '$lib/server/backend';
import { createFrontendSession } from './frontend-session.server';
import { consumeLtiNonce } from './lti-replay.server';
import { readBoundedRequestText } from '$lib/server/request-body';
import { requestIdOrCreate } from '$lib/http/request-id';

const LTI_FORM_LIMIT_BYTES = 64 * 1024;
const LTI_FORM_FIELD_LIMIT = 64;
const LTI_FORM_KEY_LIMIT_BYTES = 128;
const LTI_FORM_VALUE_LIMIT_BYTES = 16 * 1024;

export function pctEncode(value: string): string {
	return encodeURIComponent(value).replace(
		/[!'()*]/g,
		(c) => '%' + c.charCodeAt(0).toString(16).toUpperCase()
	);
}

export function signatureBaseString(
	method: string,
	launchUrl: string,
	params: Record<string, string>
): string {
	const normalized = Object.entries(params)
		.filter(([key]) => key !== 'oauth_signature')
		.map(([key, value]) => [pctEncode(key), pctEncode(value)] as const)
		.sort((a, b) => (a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : a[1] < b[1] ? -1 : a[1] > b[1] ? 1 : 0))
		.map(([key, value]) => `${key}=${value}`)
		.join('&');

	return [method.toUpperCase(), pctEncode(launchUrl), pctEncode(normalized)].join('&');
}

export function verifyOauth1Signature(
	method: string,
	launchUrl: string,
	params: Record<string, string>,
	consumerSecret: string
): boolean {
	const provided = params.oauth_signature;
	if (!provided) return false;

	const base = signatureBaseString(method, launchUrl, params);
	const signingKey = `${pctEncode(consumerSecret)}&`;
	const computed = crypto.createHmac('sha1', signingKey).update(base).digest('base64');

	const a = Buffer.from(provided);
	const b = Buffer.from(computed);
	return a.length === b.length && crypto.timingSafeEqual(a, b);
}

function fail(reason: string, requestId?: string): Response {
	const query = new URLSearchParams({ lti_error: reason });
	if (requestId) query.set('request_id', requestId);
	return new Response(null, {
		status: 303,
		headers: { location: `/?${query}` }
	});
}

type LtiRequestEvent = Pick<RequestEvent, 'request' | 'url' | 'fetch' | 'cookies'>;

export async function handleLtiLaunch(event: LtiRequestEvent): Promise<Response> {
	if (!LTI_CONSUMER_KEY || !LTI_CONSUMER_SECRET) return fail('disabled');
	const params = await readLtiForm(event.request);
	if (!params) return fail('malformed');

	if (params.oauth_consumer_key !== LTI_CONSUMER_KEY) return fail('key');
	if (params.oauth_signature_method !== 'HMAC-SHA1') {
		return fail('sigmethod');
	}
	if (
		params.oauth_version !== '1.0' ||
		params.lti_message_type !== 'basic-lti-launch-request' ||
		!params.oauth_signature ||
		!params.oauth_nonce ||
		!params.oauth_timestamp
	) {
		return fail('malformed');
	}

	const launchUrl = LTI_LAUNCH_URL || `${event.url.origin}${event.url.pathname}`;
	if (!verifyOauth1Signature('POST', launchUrl, params, LTI_CONSUMER_SECRET)) {
		return fail('signature');
	}
	const timestampSeconds = parseOauthTimestamp(params.oauth_timestamp);
	if (timestampSeconds === null) return fail('malformed');
	const requestId = requestIdOrCreate(event.request.headers.get('x-request-id'));
	try {
		const nonce = await consumeLtiNonce(
			{
				fetch: event.fetch,
				requestId,
				signal: event.request.signal
			},
			LTI_CONSUMER_KEY,
			params.oauth_nonce,
			timestampSeconds
		);
		if (nonce !== 'accepted') return fail('nonce');
	} catch (error) {
		if (event.request.signal.aborted) throw error;
		return fail('unavailable', requestId);
	}

	const apiToken = params.custom_user_api_token;
	if (!apiToken) return fail('noapi');

	let session;
	try {
		session = await createFrontendSession(
			{
				fetch: event.fetch,
				cookies: event.cookies,
				requestId,
				signal: event.request.signal
			},
			apiToken
		);
	} catch (error) {
		if (event.request.signal.aborted) throw error;
		if (
			error instanceof BackendRequestError &&
			error.status === 401 &&
			error.body.code === 'invalid_token'
		) {
			return fail('token');
		}
		return fail('unavailable', requestId);
	}
	setFrontendSessionCookie(
		event.cookies,
		session.sessionId,
		cookieSecure(event.url),
		session.expiresAtMillis
	);

	const context = params.custom_context_api_id ?? '';
	return new Response(null, {
		status: 303,
		headers: {
			location: `/signin/complete?context=${encodeURIComponent(context)}`
		}
	});
}

export function parseOauthTimestamp(value: string): number | null {
	if (!/^[1-9]\d*$/.test(value)) return null;
	const timestamp = Number(value);
	return Number.isSafeInteger(timestamp) ? timestamp : null;
}

async function readLtiForm(request: Request): Promise<Record<string, string> | null> {
	if (request.method !== 'POST') return null;
	if (
		request.headers.get('content-type')?.split(';', 1)[0].trim().toLowerCase() !==
		'application/x-www-form-urlencoded'
	) {
		return null;
	}
	let body: string | null;
	try {
		body = await readBoundedRequestText(request, LTI_FORM_LIMIT_BYTES);
	} catch (error) {
		if (request.signal.aborted) throw error;
		body = null;
	}
	if (body === null) return null;
	const params: Record<string, string> = {};
	let fields = 0;
	for (const [key, value] of new URLSearchParams(body)) {
		fields++;
		if (
			fields > LTI_FORM_FIELD_LIMIT ||
			Object.hasOwn(params, key) ||
			Buffer.byteLength(key, 'utf8') > LTI_FORM_KEY_LIMIT_BYTES ||
			Buffer.byteLength(value, 'utf8') > LTI_FORM_VALUE_LIMIT_BYTES
		) {
			return null;
		}
		params[key] = value;
	}
	return params;
}
