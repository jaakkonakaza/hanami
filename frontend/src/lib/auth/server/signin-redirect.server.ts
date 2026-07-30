import type { Cookies } from '@sveltejs/kit';
import { cookieSecure } from '$lib/server/config';

/**
 * Where to land after signing in, carried across the sign-in flow in a
 * short-lived cookie. The LTI launch itself is a cross-site POST that cannot
 * read SameSite=Lax cookies, so the launch redirects to /signin/complete,
 * a same-origin GET that can.
 */

const COOKIE_NAME = 'signin_redirect';
const MAX_AGE = 600;

export function setSigninRedirect(cookies: Cookies, path: string, requestUrl: URL) {
	const normalized = normalizeSigninRedirect(path);
	if (normalized === null) return;
	cookies.set(COOKIE_NAME, normalized, {
		path: '/',
		httpOnly: true,
		sameSite: 'lax',
		secure: cookieSecure(requestUrl),
		maxAge: MAX_AGE
	});
}

export function consumeSigninRedirect(cookies: Cookies): string | null {
	const path = cookies.get(COOKIE_NAME);
	if (path === undefined) return null;
	cookies.delete(COOKIE_NAME, { path: '/' });
	return normalizeSigninRedirect(path);
}

export function normalizeSigninRedirect(path: string): string | null {
	if (!/^\/(?!\/)/.test(path) || hasControlOrBackslash(path)) return null;

	let target: URL;
	try {
		target = new URL(path, 'https://hanami.invalid/');
	} catch {
		return null;
	}
	if (target.origin !== 'https://hanami.invalid' || target.pathname.startsWith('//')) return null;

	let decodedPath: string;
	try {
		decodedPath = decodeURIComponent(target.pathname);
	} catch {
		return null;
	}
	if (decodedPath.startsWith('//') || hasControlOrBackslash(decodedPath)) return null;

	return `${target.pathname}${target.search}${target.hash}`;
}

function hasControlOrBackslash(value: string): boolean {
	return [...value].some((character) => {
		const codePoint = character.codePointAt(0)!;
		return character === '\\' || codePoint <= 0x1f || codePoint === 0x7f;
	});
}
