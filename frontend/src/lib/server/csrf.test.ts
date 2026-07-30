import { describe, expect, test } from 'vitest';
import { acceptsRequestOrigin } from './request-origin-policy';

describe('same-origin request policy', () => {
	test.each(['GET', 'HEAD', 'OPTIONS'])('%s does not require an Origin header', (method) => {
		expect(
			acceptsRequestOrigin(
				method,
				null,
				'https://hanami.example',
				'/',
				null,
				'https://plus.example'
			)
		).toBe(true);
	});

	test.each(['POST', 'PUT', 'PATCH', 'DELETE'])('%s requires the application origin', (method) => {
		expect(
			acceptsRequestOrigin(
				method,
				'https://hanami.example',
				'https://hanami.example',
				'/',
				null,
				'https://plus.example'
			)
		).toBe(true);
		expect(
			acceptsRequestOrigin(
				method,
				'https://attacker.example',
				'https://hanami.example',
				'/',
				null,
				'https://plus.example'
			)
		).toBe(false);
		expect(
			acceptsRequestOrigin(
				method,
				null,
				'https://hanami.example',
				'/',
				null,
				'https://plus.example'
			)
		).toBe(false);
	});

	test('allows signed LTI form posts to reach the exact launch endpoint', () => {
		const args = [
			'https://hanami.example',
			'/lti/launch',
			'application/x-www-form-urlencoded; charset=UTF-8',
			'https://plus.example'
		] as const;
		expect(acceptsRequestOrigin('POST', 'https://plus.example', ...args)).toBe(true);
		expect(acceptsRequestOrigin('POST', 'https://attacker.example', ...args)).toBe(false);
		expect(acceptsRequestOrigin('POST', null, ...args)).toBe(true);
		expect(acceptsRequestOrigin('POST', 'null', ...args)).toBe(true);
		expect(
			acceptsRequestOrigin(
				'POST',
				'https://plus.example',
				'https://hanami.example',
				'/lti/other',
				'application/x-www-form-urlencoded',
				'https://plus.example'
			)
		).toBe(false);
		for (const method of ['PUT', 'PATCH', 'DELETE']) {
			expect(
				acceptsRequestOrigin(
					method,
					'https://plus.example',
					'https://hanami.example',
					'/lti/launch',
					'application/x-www-form-urlencoded',
					'https://plus.example'
				)
			).toBe(false);
		}
		expect(
			acceptsRequestOrigin(
				'POST',
				'https://plus.example',
				'https://hanami.example',
				'/lti/launch',
				'application/json',
				'https://plus.example'
			)
		).toBe(false);
		expect(
			acceptsRequestOrigin(
				'POST',
				'https://plus.example',
				'https://hanami.example',
				'/lti/launch',
				' application/x-www-form-urlencoded ',
				'https://plus.example'
			)
		).toBe(true);
		expect(
			acceptsRequestOrigin(
				'POST',
				'https://plus.example',
				'https://hanami.example',
				'/lti/launch',
				null,
				'https://plus.example'
			)
		).toBe(false);
	});
});
