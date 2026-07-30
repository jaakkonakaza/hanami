import { afterEach, describe, expect, it, vi } from 'vitest';

const defaults = {
	ALLOW_INSECURE_HTTP: false,
	APLUS_URL: '',
	BACKEND_URL: 'http://backend.test',
	COOKIE_SECURE: '',
	DOCS_URL: '',
	FRONTEND_SERVICE_SECRET: 'frontend-service-secret-with-at-least-32-bytes',
	GITHUB_URL: 'https://github.com/example/hanami',
	HANAMI_VERSION: '',
	LICENSE_URL: '',
	LTI_ALLOW_WEAK_SECRET: false,
	LTI_CONSUMER_KEY: '',
	LTI_CONSUMER_SECRET: '',
	LTI_LAUNCH_URL: '',
	PRIVACY_CONTROLLER_CONTACT: 'privacy@example.test',
	PRIVACY_CONTROLLER_NAME: 'Example University'
};

async function loadConfig(
	overrides: Partial<typeof defaults> = {},
	environment: { building?: boolean; dev?: boolean } = {}
) {
	vi.resetModules();
	vi.doMock('$app/env/private', () => ({ ...defaults, ...overrides }));
	vi.doMock('$app/env', () => ({ building: false, dev: false, ...environment }));
	return await import('./config');
}

afterEach(() => {
	vi.doUnmock('$app/env/private');
	vi.doUnmock('$app/env');
});

describe('frontend configuration', () => {
	it('normalizes owned origins and validates browser-facing links', async () => {
		const config = await loadConfig({
			APLUS_URL: 'https://plus.example/',
			DOCS_URL: 'https://docs.example/guide',
			LICENSE_URL: 'https://example.test/license'
		});
		expect(config.BACKEND_URL).toBe('http://backend.test');
		expect(config.APLUS_URL).toBe('https://plus.example');
		expect(config.DOCS_URL).toBe('https://docs.example/guide');
		expect(config.LICENSE_URL).toBe('https://example.test/license');
	});

	it('uses the project links when optional browser links are empty', async () => {
		const config = await loadConfig({ GITHUB_URL: '' });
		expect(config.GITHUB_URL).toBe('https://github.com/jaakkonakaza/hanami');
		expect(config.LICENSE_URL).toBe('https://github.com/jaakkonakaza/hanami/blob/main/LICENSE');
	});

	it.each([
		{ BACKEND_URL: 'https://backend.test/internal' },
		{ APLUS_URL: 'ftp://plus.example' },
		{ DOCS_URL: 'https://user:secret@docs.example' },
		{ LICENSE_URL: 'javascript:alert(1)' },
		{ LTI_LAUNCH_URL: 'https://user:secret@hanami.test/lti/launch' },
		{ LTI_LAUNCH_URL: 'https://hanami.test/lti/launch?tenant=1' },
		{ LTI_LAUNCH_URL: 'https://hanami.test/other' },
		{ PRIVACY_CONTROLLER_CONTACT: 'https://user:secret@example.test/data-requests' }
	])('rejects unsafe URL configuration', async (override) => {
		await expect(loadConfig(override)).rejects.toThrow();
	});

	it('requires paired, strong LTI credentials', async () => {
		await expect(loadConfig({ LTI_CONSUMER_KEY: 'hanami' })).rejects.toThrow(
			'must be configured together'
		);
		await expect(
			loadConfig({
				APLUS_URL: 'https://plus.example',
				LTI_CONSUMER_KEY: 'hanami',
				LTI_CONSUMER_SECRET: 'change-me'
			})
		).rejects.toThrow('at least 32 UTF-8 bytes');
		await expect(
			loadConfig({
				APLUS_URL: 'https://plus.example',
				LTI_ALLOW_WEAK_SECRET: true,
				LTI_CONSUMER_KEY: 'hanami',
				LTI_CONSUMER_SECRET: 'change-me'
			})
		).resolves.toBeDefined();
		await expect(
			loadConfig({
				APLUS_URL: 'https://plus.example',
				LTI_CONSUMER_KEY: 'hanami-test-course',
				LTI_CONSUMER_SECRET: 'test-course-lti-signing-secret-development-only'
			})
		).rejects.toThrow('known development value');
		await expect(
			loadConfig({
				APLUS_URL: 'https://plus.example',
				LTI_ALLOW_WEAK_SECRET: true,
				LTI_CONSUMER_KEY: 'hanami-test-course',
				LTI_CONSUMER_SECRET: 'test-course-lti-signing-secret-development-only'
			})
		).resolves.toBeDefined();
		await expect(
			loadConfig({
				LTI_ALLOW_WEAK_SECRET: true,
				LTI_CONSUMER_KEY: 'hanami',
				LTI_CONSUMER_SECRET: 'change-me'
			})
		).rejects.toThrow('APLUS_URL is required');
		await expect(loadConfig({ LTI_LAUNCH_URL: 'https://hanami.test/lti/launch' })).rejects.toThrow(
			'requires LTI sign-in credentials'
		);
	});

	it('refuses the published development service secret once the app serves requests', async () => {
		await expect(
			loadConfig({ FRONTEND_SERVICE_SECRET: 'test-course-frontend-service-secret' })
		).rejects.toThrow('known development value');
	});

	it.each([{ building: true }, { dev: true }])(
		'accepts the published development service secret while building or developing',
		async (environment) => {
			const config = await loadConfig(
				{ FRONTEND_SERVICE_SECRET: 'test-course-frontend-service-secret' },
				environment
			);
			expect(config.FRONTEND_SERVICE_SECRET).toBe('test-course-frontend-service-secret');
		}
	);

	it('requires a named privacy controller once the app serves requests', async () => {
		await expect(loadConfig({ PRIVACY_CONTROLLER_NAME: '' })).rejects.toThrow(
			'must name the party responsible for personal data'
		);
		await expect(loadConfig({ PRIVACY_CONTROLLER_CONTACT: '   ' })).rejects.toThrow(
			'must name the party responsible for personal data'
		);

		const configured = await loadConfig({ PRIVACY_CONTROLLER_NAME: '  Example University  ' });
		expect(configured.PRIVACY_CONTROLLER_NAME).toBe('Example University');
		expect(configured.PRIVACY_CONTROLLER_CONTACT).toBe('privacy@example.test');

		const emailBeginningWithHttp = await loadConfig({
			PRIVACY_CONTROLLER_CONTACT: 'http@example.test'
		});
		expect(emailBeginningWithHttp.PRIVACY_CONTROLLER_CONTACT).toBe('http@example.test');
	});

	it.each([{ building: true }, { dev: true }])(
		'leaves the privacy controller unset while building or developing',
		async (environment) => {
			const config = await loadConfig(
				{ PRIVACY_CONTROLLER_CONTACT: '', PRIVACY_CONTROLLER_NAME: '' },
				environment
			);
			expect(config.PRIVACY_CONTROLLER_NAME).toBe('');
			expect(config.PRIVACY_CONTROLLER_CONTACT).toBe('');
		}
	);

	it('derives cookie security from deployment policy', async () => {
		const automatic = await loadConfig();
		expect(automatic.cookieSecure(new URL('http://localhost'))).toBe(false);
		expect(automatic.cookieSecure(new URL('http://127.0.0.2'))).toBe(false);
		expect(automatic.cookieSecure(new URL('https://hanami.test'))).toBe(true);
		expect(() => automatic.cookieSecure(new URL('http://hanami.test'))).toThrow(
			'explicit local-development opt-in'
		);

		const forced = await loadConfig({ COOKIE_SECURE: 'true' });
		expect(forced.cookieSecure(new URL('http://localhost'))).toBe(true);

		const insecureDevelopment = await loadConfig({ ALLOW_INSECURE_HTTP: true });
		expect(insecureDevelopment.cookieSecure(new URL('http://hanami.test'))).toBe(false);
	});

	it('does not let an unexpected override disable secure cookies on HTTPS', async () => {
		const config = await loadConfig({ COOKIE_SECURE: 'false' });
		expect(config.cookieSecure(new URL('https://hanami.test'))).toBe(true);
	});
});
