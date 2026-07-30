import { afterEach, describe, expect, it, vi } from 'vitest';

async function loadPrivacyPage(name: string, contact: string) {
	vi.resetModules();
	vi.doMock('$lib/server/config', () => ({
		PRIVACY_CONTROLLER_NAME: name,
		PRIVACY_CONTROLLER_CONTACT: contact
	}));
	const page = await import('./+page.server');
	return { csr: page.csr, data: page.load() };
}

afterEach(() => {
	vi.doUnmock('$lib/server/config');
});

describe('privacy page', () => {
	it('offers an email contact as a mail link and a web contact as itself', async () => {
		await expect(loadPrivacyPage('Example University', 'privacy@example.test')).resolves.toEqual({
			csr: false,
			data: {
				controller: {
					name: 'Example University',
					contact: 'privacy@example.test',
					contactHref: 'mailto:privacy@example.test'
				}
			}
		});
		await expect(
			loadPrivacyPage('Example University', 'https://example.test/data-requests')
		).resolves.toEqual({
			csr: false,
			data: {
				controller: {
					name: 'Example University',
					contact: 'https://example.test/data-requests',
					contactHref: 'https://example.test/data-requests'
				}
			}
		});
	});

	it('names no controller while the deployment is unconfigured', async () => {
		await expect(loadPrivacyPage('', '')).resolves.toEqual({
			csr: false,
			data: { controller: null }
		});
		await expect(loadPrivacyPage('Example University', '')).resolves.toEqual({
			csr: false,
			data: { controller: null }
		});
	});
});
