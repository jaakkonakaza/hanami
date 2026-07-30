import { describe, expect, it } from 'vitest';
import { safeLtiLoginUrl } from './lti-login-url';

describe('A+ LTI login URL', () => {
	it('accepts the configured origin and exact endpoint shape', () => {
		expect(
			safeLtiLoginUrl('https://plus.example/course/lti-login/7/', 'https://plus.example')
		).toBe('https://plus.example/course/lti-login/7/');
	});

	it.each([
		'https://evil.example/course/lti-login/7/',
		'https://user@plus.example/course/lti-login/7/',
		'https://plus.example/course/lti-login/7/?next=evil',
		'https://plus.example/course/lti-login/7/#fragment',
		'https://plus.example/login'
	])('rejects unsafe URL %s', (value) => {
		expect(safeLtiLoginUrl(value, 'https://plus.example')).toBeNull();
	});
});
