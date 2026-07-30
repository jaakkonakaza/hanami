import { describe, expect, it, vi } from 'vitest';
import { testCookies } from '$lib/server/test-fixtures';

vi.mock(import('$lib/server/config'), () => ({
	cookieSecure: (url: URL) => url.protocol === 'https:' || url.hostname === 'proxy.test'
}));

import {
	consumeSigninRedirect,
	normalizeSigninRedirect,
	setSigninRedirect
} from './signin-redirect.server';

describe('sign-in redirect', () => {
	it('normalizes a same-origin destination before storing it', () => {
		const cookies = testCookies();

		setSigninRedirect(
			cookies,
			'/courses/../programming-1?tab=grading#ready',
			new URL('https://hanami.test')
		);

		expect(cookies.set).toHaveBeenCalledExactlyOnceWith(
			'signin_redirect',
			'/programming-1?tab=grading#ready',
			expect.objectContaining({
				path: '/',
				httpOnly: true,
				sameSite: 'lax',
				secure: true
			})
		);
		expect(consumeSigninRedirect(cookies)).toBe('/programming-1?tab=grading#ready');
		expect(cookies.delete).toHaveBeenCalledExactlyOnceWith('signin_redirect', { path: '/' });
	});

	it('uses the centralized cookie policy behind a TLS-terminating proxy', () => {
		const cookies = testCookies();

		setSigninRedirect(cookies, '/programming-1', new URL('http://proxy.test'));

		expect(cookies.set).toHaveBeenCalledExactlyOnceWith(
			'signin_redirect',
			'/programming-1',
			expect.objectContaining({ secure: true })
		);
	});

	it.each([
		'//attacker.test/path',
		'///attacker.test/path',
		'/\\\\attacker.test/path',
		'/path\\to\\page',
		'/%5c%5cattacker.test/path',
		'/%2f%2fattacker.test/path',
		'/path\nlocation: https://attacker.test',
		'/path\u007f'
	])('rejects unsafe destination %j', (path) => {
		expect(normalizeSigninRedirect(path)).toBeNull();
		const cookies = testCookies();
		setSigninRedirect(cookies, path, new URL('https://hanami.test'));
		expect(cookies.set).not.toHaveBeenCalled();
	});

	it('deletes an unsafe stored destination without returning it', () => {
		const cookies = {
			...testCookies(),
			get: vi.fn(() => '/\\attacker.test')
		};

		expect(consumeSigninRedirect(cookies)).toBeNull();
		expect(cookies.delete).toHaveBeenCalledExactlyOnceWith('signin_redirect', {
			path: '/'
		});
	});
});
