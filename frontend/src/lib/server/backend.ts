import type { Cookies, RequestEvent } from '@sveltejs/kit';
import { getRequestEvent } from '$app/server';
import { BACKEND_URL, FRONTEND_SERVICE_SECRET } from './config';
import {
	readBoundedResponseBytes,
	readBoundedResponseText,
	ResponseBodyTooLargeError
} from '$lib/http/bounded-response';
import { requestIdOrCreate, safeRequestId } from '$lib/http/request-id';

const SESSION_COOKIE = 'hanami_session';
const FRONTEND_API_PREFIX = '/internal/frontend';
const SESSION_TIMEOUT_MS = 15_000;
const READ_TIMEOUT_MS = 30_000;
const WRITE_TIMEOUT_MS = 60_000;
const DELIVERY_TIMEOUT_MS = 120_000;
const ERROR_BODY_LIMIT = 4 * 1024;
/** The backend bounds a stored assessment (MAX_ASSESSMENT_BYTES) below this ceiling, so a row it
 *  accepts can always be read back. Lowering this without lowering that bound strands rows. */
const DEFAULT_JSON_LIMIT = 2 * 1024 * 1024;
const SUBMISSION_JSON_LIMIT = 25 * 1024 * 1024;

export type FetchContext = {
	fetch: typeof fetch;
	cookies: Cookies;
	requestId: string;
	signal: AbortSignal;
	canClearSessionCookie?: boolean;
};

const requestTimings = new WeakMap<AbortSignal, Map<string, number>>();
const inflightBackendReads = new WeakMap<AbortSignal, Map<string, Promise<Response>>>();

export function serverTimings(signal: AbortSignal): ReadonlyMap<string, number> {
	return requestTimings.get(signal) ?? new Map();
}

function recordTiming(signal: AbortSignal, phase: string, startedAt: number): void {
	const timings = requestTimings.get(signal) ?? new Map<string, number>();
	timings.set(phase, (timings.get(phase) ?? 0) + (performance.now() - startedAt));
	requestTimings.set(signal, timings);
}

type RequestContextEvent = Pick<RequestEvent, 'fetch' | 'cookies' | 'request'> & {
	isRemoteRequest?: boolean;
};

export type BackendRequestInit = RequestInit & {
	timeoutMs?: number;
	responseLimitBytes?: number;
	streamResponse?: boolean;
};

export type BackendErrorBody = {
	code: string;
	detail?: string;
	requestId?: string;
	fieldErrors?: Record<string, string[]>;
};

export function requestContext(): FetchContext {
	return requestContextFromEvent(getRequestEvent());
}

export function requestContextFromEvent(event: RequestContextEvent): FetchContext {
	return {
		fetch: event.fetch,
		cookies: event.cookies,
		requestId: requestIdOrCreate(event.request.headers.get('x-request-id')),
		signal: event.request.signal,
		canClearSessionCookie: event.isRemoteRequest !== true
	};
}

export function detachedRequestContextFromEvent(event: RequestContextEvent): FetchContext {
	return {
		...requestContextFromEvent(event),
		fetch: globalThis.fetch,
		canClearSessionCookie: false
	};
}

export class BackendRequestError extends Error {
	constructor(
		readonly status: number,
		readonly body: BackendErrorBody
	) {
		super(body.detail ?? body.code);
	}
}

export class InvalidSessionError extends Error {
	constructor() {
		super('Hanami session is missing or was rejected');
	}
}

async function decodeBackendError(response: Response): Promise<BackendErrorBody> {
	const fallback = {
		code: `http_${response.status}`,
		requestId: safeRequestId(response.headers.get('x-request-id'))
	};
	const text = await readBoundedResponseText(response, ERROR_BODY_LIMIT).catch(() => '');
	if (!text || mediaType(response.headers.get('content-type')) !== 'application/json') {
		return fallback;
	}
	try {
		const value: unknown = JSON.parse(text);
		return parseBackendErrorBody(value, response.status, fallback.requestId);
	} catch {
		return fallback;
	}
}

export function parseBackendErrorBody(
	value: unknown,
	status: number,
	requestId?: string
): BackendErrorBody {
	if (!isRecord(value)) return { code: `http_${status}`, requestId: safeRequestId(requestId) };
	return {
		code: typeof value.code === 'string' ? value.code : `http_${status}`,
		detail: typeof value.detail === 'string' ? value.detail : undefined,
		requestId:
			typeof value.requestId === 'string'
				? (safeRequestId(value.requestId) ?? safeRequestId(requestId))
				: safeRequestId(requestId),
		fieldErrors: parseFieldErrors(value.fieldErrors)
	};
}

export async function backendFetch(
	ctx: FetchContext,
	path: string,
	init: BackendRequestInit = {}
): Promise<Response> {
	const sessionId = ctx.cookies.get(SESSION_COOKIE);
	if (!sessionId) rejectSession(ctx);
	const key = coalescedReadKey(path, init);
	if (!key) return await timedBackendRequest(ctx, path, init, sessionId);
	const reads = inflightBackendReads.get(ctx.signal) ?? new Map<string, Promise<Response>>();
	inflightBackendReads.set(ctx.signal, reads);
	let request = reads.get(key);
	if (!request) {
		request = timedBackendRequest(ctx, path, init, sessionId);
		reads.set(key, request);
		const clear = () => {
			if (reads.get(key) === request) reads.delete(key);
		};
		void request.then(clear, clear);
	}
	return (await request).clone();
}

async function timedBackendRequest(
	ctx: FetchContext,
	path: string,
	init: BackendRequestInit,
	sessionId: string
): Promise<Response> {
	const startedAt = performance.now();
	try {
		return await requestBackend(ctx, path, init, sessionId, responseLimitFor(path), () =>
			rejectSession(ctx)
		);
	} finally {
		recordTiming(ctx.signal, 'backend', startedAt);
	}
}

function coalescedReadKey(path: string, init: BackendRequestInit): string | null {
	const method = (init.method ?? 'GET').toUpperCase();
	if (
		(method !== 'GET' && method !== 'HEAD') ||
		init.streamResponse ||
		init.signal !== undefined ||
		path.includes('/submissions/')
	) {
		return null;
	}
	const headers = [...new Headers(init.headers).entries()].sort(([left], [right]) =>
		left.localeCompare(right)
	);
	return JSON.stringify([
		method,
		path,
		headers,
		init.timeoutMs ?? null,
		init.responseLimitBytes ?? null
	]);
}

export async function backendServiceFetch(
	ctx: Pick<FetchContext, 'fetch' | 'requestId' | 'signal'>,
	path: string,
	init: BackendRequestInit = {}
): Promise<Response> {
	return requestBackend(ctx, path, init, undefined, DEFAULT_JSON_LIMIT);
}

async function requestBackend(
	ctx: Pick<FetchContext, 'fetch' | 'requestId' | 'signal'>,
	path: string,
	init: BackendRequestInit,
	sessionId: string | undefined,
	defaultResponseLimitBytes: number,
	onUnauthorized?: () => never
): Promise<Response> {
	const {
		timeoutMs = operationTimeoutMs(path, init.method),
		responseLimitBytes = defaultResponseLimitBytes,
		streamResponse = false,
		signal = ctx.signal,
		...requestInit
	} = init;
	const headers = new Headers(requestInit.headers);
	headers.delete('Cookie');
	if (!headers.has('Accept')) headers.set('Accept', 'application/json');
	const hasBody = requestInit.body !== undefined && requestInit.body !== null;
	const isFormDataBody = typeof FormData !== 'undefined' && requestInit.body instanceof FormData;
	if (hasBody && !headers.has('Content-Type') && !isFormDataBody) {
		throw new TypeError('Backend request bodies require a Content-Type header');
	}
	if (sessionId) headers.set('Authorization', `Bearer ${sessionId}`);
	else headers.delete('Authorization');
	headers.set('X-Hanami-Frontend-Secret', FRONTEND_SERVICE_SECRET);
	headers.set('X-Request-ID', requestIdOrCreate(ctx.requestId));
	const fetchInit: RequestInit & { duplex?: 'half' } = {
		...requestInit,
		credentials: 'omit',
		redirect: 'manual',
		signal: combinedSignal(signal, timeoutMs),
		headers,
		...(requestInit.body === undefined || requestInit.body === null
			? {}
			: { duplex: 'half' as const })
	};
	const response = await ctx.fetch(frontendApiUrl(path), fetchInit);
	if (response.status >= 300 && response.status < 400) {
		await response.body?.cancel().catch(() => undefined);
		throw new BackendRequestError(502, {
			code: 'backend_redirect_rejected',
			requestId: safeRequestId(response.headers.get('x-request-id'))
		});
	}
	if (streamResponse && response.ok) return response;
	await validateResponseContentType(response, headers.get('Accept'));
	const buffered = await bufferBoundedResponse(
		response,
		response.ok ? responseLimitBytes : ERROR_BODY_LIMIT
	);
	if (buffered.status === 401 && onUnauthorized) {
		const error = await decodeBackendError(buffered.clone());
		if (error.code === 'invalid_session') onUnauthorized();
	}
	return buffered;
}

function operationTimeoutMs(path: string, method = 'GET'): number {
	if (path === '/session' || path === '/sessions' || path === '/lti/nonces') {
		return SESSION_TIMEOUT_MS;
	}
	if (path.includes('/submissions/') || path.endsWith('/email') || path.endsWith('/send')) {
		return DELIVERY_TIMEOUT_MS;
	}
	return method.toUpperCase() === 'GET' || method.toUpperCase() === 'HEAD'
		? READ_TIMEOUT_MS
		: WRITE_TIMEOUT_MS;
}

export function setFrontendSessionCookie(
	cookies: Cookies,
	sessionId: string,
	secure: boolean,
	expiresAtMillis: number
): void {
	cookies.set(SESSION_COOKIE, sessionId, {
		path: '/',
		httpOnly: true,
		sameSite: 'lax',
		secure,
		maxAge: Math.max(0, Math.floor((expiresAtMillis - Date.now()) / 1000))
	});
}

export function clearFrontendSessionCookie(cookies: Cookies, secure?: boolean): void {
	cookies.delete(SESSION_COOKIE, {
		path: '/',
		...(secure === undefined ? {} : { secure })
	});
}

function frontendApiUrl(path: string): string {
	validateOperationPath(path);
	if (path === FRONTEND_API_PREFIX || path.startsWith(`${FRONTEND_API_PREFIX}/`)) {
		throw new TypeError('Backend path must be relative to the frontend API boundary');
	}
	const url = new URL(`${FRONTEND_API_PREFIX}${path}`, `${BACKEND_URL}/`);
	if (
		url.origin !== new URL(BACKEND_URL).origin ||
		(url.pathname !== FRONTEND_API_PREFIX && !url.pathname.startsWith(`${FRONTEND_API_PREFIX}/`))
	)
		throw new TypeError('Backend path escaped the configured origin');
	return url.toString();
}

function validateOperationPath(path: string): void {
	if (!path.startsWith('/') || path.startsWith('//')) {
		throw new TypeError('Backend path must be relative to the configured origin');
	}
	if (path.includes('#') || path.includes('\\')) {
		throw new TypeError('Backend path contains unsupported URL syntax');
	}
	const pathname = path.split('?', 1)[0];
	for (const segment of pathname.split('/')) {
		let decoded: string;
		try {
			decoded = decodeURIComponent(segment);
		} catch {
			throw new TypeError('Backend path contains invalid percent encoding');
		}
		if (decoded === '.' || decoded === '..' || decoded.includes('/') || decoded.includes('\\')) {
			throw new TypeError('Backend path contains an unsafe segment');
		}
	}
}

function responseLimitFor(path: string): number {
	return path.includes('/submissions/') && !path.endsWith('/archive')
		? SUBMISSION_JSON_LIMIT
		: DEFAULT_JSON_LIMIT;
}

async function validateResponseContentType(
	response: Response,
	accept: string | null
): Promise<void> {
	if (!response.ok || response.status === 204 || response.status === 205 || response.status === 304)
		return;
	const contentType = mediaType(response.headers.get('content-type'));
	const acceptedTypes = accept?.split(',').map((value) => mediaType(value)) ?? [];
	const valid = acceptedTypes.includes('text/csv')
		? contentType === 'text/csv'
		: contentType === 'application/json';
	if (!valid) {
		await response.body?.cancel().catch(() => undefined);
		throw new BackendRequestError(502, {
			code: 'invalid_backend_content_type',
			requestId: safeRequestId(response.headers.get('x-request-id'))
		});
	}
}

function mediaType(value: string | null): string | undefined {
	return value?.split(';', 1)[0].trim().toLowerCase() || undefined;
}

function combinedSignal(signal: AbortSignal | null | undefined, timeoutMs: number): AbortSignal {
	const timeout = AbortSignal.timeout(timeoutMs);
	return signal ? AbortSignal.any([signal, timeout]) : timeout;
}

async function bufferBoundedResponse(response: Response, limit: number): Promise<Response> {
	try {
		const body = await readBoundedResponseBytes(response, limit);
		if (response.status === 204 || response.status === 205 || response.status === 304) {
			return new Response(null, {
				status: response.status,
				statusText: response.statusText,
				headers: response.headers
			});
		}
		const arrayBuffer = body.buffer.slice(
			body.byteOffset,
			body.byteOffset + body.byteLength
		) as ArrayBuffer;
		return new Response(arrayBuffer, {
			status: response.status,
			statusText: response.statusText,
			headers: response.headers
		});
	} catch (error) {
		if (error instanceof ResponseBodyTooLargeError) throw responseTooLarge(response);
		throw error;
	}
}

function responseTooLarge(response: Response): BackendRequestError {
	return new BackendRequestError(502, {
		code: 'backend_response_too_large',
		requestId: safeRequestId(response.headers.get('x-request-id'))
	});
}

function parseFieldErrors(value: unknown): Record<string, string[]> | undefined {
	if (!isRecord(value)) return undefined;
	const entries = Object.entries(value).filter(
		(entry): entry is [string, string[]] =>
			Array.isArray(entry[1]) && entry[1].every((item) => typeof item === 'string')
	);
	return entries.length === Object.keys(value).length ? Object.fromEntries(entries) : undefined;
}

function isRecord(value: unknown): value is Record<string, unknown> {
	return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function rejectSession(ctx: FetchContext): never {
	if (ctx.canClearSessionCookie !== false) clearFrontendSessionCookie(ctx.cookies);
	throw new InvalidSessionError();
}
