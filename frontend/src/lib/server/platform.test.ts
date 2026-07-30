import { describe, expect, it } from 'vitest';
import { isAppleUserAgent } from './platform';

describe('isAppleUserAgent', () => {
	it.each([
		'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)',
		'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X)',
		'Mozilla/5.0 (iPad; CPU OS 18_0 like Mac OS X)'
	])('recognizes Apple platforms', (userAgent) => {
		expect(isAppleUserAgent(userAgent)).toBe(true);
	});

	it.each([null, 'Mozilla/5.0 (Windows NT 10.0; Win64; x64)', 'Mozilla/5.0 (X11; Linux x86_64)'])(
		'recognizes non-Apple platforms',
		(userAgent) => {
			expect(isAppleUserAgent(userAgent)).toBe(false);
		}
	);
});
