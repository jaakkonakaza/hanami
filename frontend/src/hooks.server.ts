import type { Handle, HandleServerError } from '@sveltejs/kit';
import {
	DEFAULT_DARK_CODE_THEME,
	DEFAULT_LIGHT_CODE_THEME,
	isDarkCodeTheme,
	isLightCodeTheme
} from '$lib/settings/code-themes';
import { sequence } from '@sveltejs/kit/hooks';
import { paraglideMiddleware } from '$lib/paraglide/server';
import { getSession } from '$lib/auth/session.server';
import { APLUS_URL, cookieSecure } from '$lib/server/config';
import { compressResponse } from '$lib/server/compression';
import { sameOriginHandler } from '$lib/server/csrf';
import {
	BackendRequestError,
	InvalidSessionError,
	requestContextFromEvent,
	serverTimings
} from '$lib/server/backend';
import { requestIdOrCreate } from '$lib/http/request-id';

const handleRequestId: Handle = async ({ event, resolve }) => {
	const requestId = requestIdOrCreate(event.request.headers.get('x-request-id'));
	const headers = new Headers(event.request.headers);
	headers.set('x-request-id', requestId);
	// The body is forwarded explicitly because `new Request(request, init)` tees a
	// streamed body rather than passing it along, and under Bun the branch nobody
	// reads stalls the branch that is read, so every request with a body hangs.
	event.request = new Request(event.request.url, {
		method: event.request.method,
		headers,
		body: event.request.body,
		signal: event.request.signal,
		duplex: 'half'
	} as RequestInit & { duplex: 'half' });
	const response = await resolve(event);
	response.headers.set('X-Request-ID', requestId);
	return response;
};

export const handleError: HandleServerError = ({ error, event, status }) => {
	const requestId = requestIdOrCreate(event.request.headers.get('x-request-id'));
	// A backend refusal is the client's answer, not a server fault, so it is neither logged as one
	// nor reported as 500. This covers the race where a role changes between the gate and the call.
	const refused = error instanceof BackendRequestError && error.status < 500;
	if (
		status !== 404 &&
		!refused &&
		!(error instanceof InvalidSessionError) &&
		!isExpectedCancellation(error)
	) {
		console.error('Rendering failed', { requestId, error });
	}
	return { message: 'The page could not be rendered', requestId };
};

function isExpectedCancellation(error: unknown): boolean {
	let current = error;
	for (let depth = 0; depth < 4 && current instanceof Error; depth++) {
		if (
			current.name === 'AbortError' ||
			/aborted|connection (?:closed|reset)|ECONNRESET|UND_ERR_ABORTED/i.test(current.message)
		) {
			return true;
		}
		current = current.cause;
	}
	return false;
}

const handleServerTiming: Handle = async ({ event, resolve }) => {
	const startedAt = performance.now();
	const initialSignal = event.request.signal;
	const response = await resolve(event);
	const timings = new Map(serverTimings(initialSignal));
	if (event.request.signal !== initialSignal) {
		for (const [name, duration] of serverTimings(event.request.signal)) {
			timings.set(name, (timings.get(name) ?? 0) + duration);
		}
	}
	const phases = [...timings].map(([name, duration]) => `${name};dur=${duration.toFixed(1)}`);
	phases.push(`app;dur=${(performance.now() - startedAt).toFixed(1)}`);
	response.headers.set('Server-Timing', phases.join(', '));
	return response;
};

const handleSecurityHeaders: Handle = async ({ event, resolve }) => {
	const response = await resolve(event);
	response.headers.set('X-Content-Type-Options', 'nosniff');
	response.headers.set('X-Frame-Options', 'DENY');
	response.headers.set('Referrer-Policy', 'strict-origin-when-cross-origin');
	if (event.url.protocol === 'https:') {
		response.headers.set('Strict-Transport-Security', 'max-age=31536000; includeSubDomains');
	}
	return response;
};

const handleCompression: Handle = async ({ event, resolve }) =>
	compressResponse(event.request, await resolve(event));

const PREFERENCE_COOKIE_MAX_AGE = 60 * 60 * 24 * 365;

const handleSession: Handle = async ({ event, resolve }) => {
	event.locals.me = null;
	event.locals.userPreferences = null;
	if (
		!event.cookies.get('hanami_session') ||
		event.isRemoteRequest ||
		event.route.id === null ||
		event.url.pathname === '/health' ||
		event.url.pathname.startsWith('/auth/')
	) {
		return resolve(event);
	}
	const session = await getSession(requestContextFromEvent(event));
	event.locals.me = session?.me ?? null;
	const preferences = session?.preferences ?? null;
	event.locals.userPreferences = preferences;
	if (preferences) {
		const cookie = {
			path: '/',
			sameSite: 'lax' as const,
			secure: cookieSecure(event.url),
			maxAge: PREFERENCE_COOKIE_MAX_AGE
		};
		const mirror = (name: string, value: string | null) => {
			if (value) {
				if (event.cookies.get(name) !== value) event.cookies.set(name, value, cookie);
			} else if (event.cookies.get(name) !== undefined) {
				event.cookies.delete(name, { path: '/', secure: cookie.secure });
			}
		};
		mirror('PARAGLIDE_LOCALE', preferences.locale);
		mirror('theme', preferences.themeMode);
		mirror('code-theme-mode', preferences.codeThemeMode);
		mirror('code-light-theme', preferences.lightCodeTheme);
		mirror('code-dark-theme', preferences.darkCodeTheme);
	}
	return resolve(event);
};

const handleTheme: Handle = ({ event, resolve }) => {
	const preferences = event.locals.userPreferences;
	const theme = preferences ? preferences.themeMode : event.cookies.get('theme');
	const mode = theme === 'light' || theme === 'dark' ? theme : '';
	const codeModeCookie = preferences
		? preferences.codeThemeMode
		: event.cookies.get('code-theme-mode');
	const codeMode =
		codeModeCookie === 'light' || codeModeCookie === 'dark' ? codeModeCookie : 'system';
	const lightThemeCookie = preferences
		? (preferences.lightCodeTheme ?? undefined)
		: event.cookies.get('code-light-theme');
	const lightTheme = isLightCodeTheme(lightThemeCookie)
		? lightThemeCookie
		: DEFAULT_LIGHT_CODE_THEME;
	const darkThemeCookie = preferences
		? (preferences.darkCodeTheme ?? undefined)
		: event.cookies.get('code-dark-theme');
	const darkTheme = isDarkCodeTheme(darkThemeCookie) ? darkThemeCookie : DEFAULT_DARK_CODE_THEME;
	return resolve(event, {
		preload: ({ type, path }) =>
			type === 'js' ||
			type === 'css' ||
			(type === 'font' &&
				path.endsWith('.woff2') &&
				(path.includes('dm-sans-latin-400-normal') || path.includes('space-grotesk-wght'))),
		transformPageChunk: ({ html }) =>
			html
				.replace('%theme.mode%', mode)
				.replace('%theme.codeMode%', codeMode)
				.replace('%theme.codeLight%', lightTheme)
				.replace('%theme.codeDark%', darkTheme)
	});
};

const handleParaglide: Handle = ({ event, resolve }) => {
	let paraglideRequest = event.request;
	const preferences = event.locals.userPreferences;
	if (preferences) {
		const headers = new Headers(event.request.headers);
		const existing = headers.get('cookie') ?? '';
		const cookies = existing
			.split(';')
			.map((part) => part.trim())
			.filter((part) => part && !part.startsWith('PARAGLIDE_LOCALE='));
		if (preferences.locale) cookies.push(`PARAGLIDE_LOCALE=${preferences.locale}`);
		headers.set('cookie', cookies.join('; '));
		paraglideRequest = new Request(event.request, { headers });
	}
	return paraglideMiddleware(paraglideRequest, ({ request, locale }) => {
		event.request = request;

		return resolve(event, {
			transformPageChunk: ({ html }) => html.replace('%paraglide.lang%', locale)
		});
	});
};

export const handle: Handle = sequence(
	handleRequestId,
	handleServerTiming,
	handleSecurityHeaders,
	handleCompression,
	sameOriginHandler(APLUS_URL),
	handleSession,
	handleTheme,
	handleParaglide
);
