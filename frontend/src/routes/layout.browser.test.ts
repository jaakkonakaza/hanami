import { beforeEach, expect, test, vi } from 'vitest';
import { page, userEvent } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import RootLayoutTestHarness from './RootLayoutTestHarness.svelte';

const { appPage } = vi.hoisted(() => ({
	appPage: {
		data: {},
		error: null,
		form: null,
		params: {},
		route: { id: '/privacy' },
		state: {},
		status: 200,
		url: new URL('https://hanami.example/privacy')
	} as typeof import('$app/state').page
}));

vi.mock(import('$app/navigation'), async (importOriginal) => ({
	...(await importOriginal()),
	afterNavigate: vi.fn(),
	goto: vi.fn()
}));

vi.mock(import('$app/state'), () => ({
	navigating: {
		complete: null,
		delta: null,
		from: null,
		to: null,
		type: null,
		willUnload: null
	},
	page: appPage
}));

beforeEach(() => {
	appPage.route.id = '/privacy';
	appPage.url = new URL('https://hanami.example/privacy') as typeof appPage.url;
});

test('renders the privacy page without the application shell', async () => {
	await render(RootLayoutTestHarness);

	await expect.element(page.getByText('Standalone privacy content')).toBeVisible();
	expect(document.querySelector('[data-hanami-shell]')).toBeNull();
});

test('opens settings with the first enabled click on the landing page', async () => {
	appPage.route.id = '/';
	appPage.url = new URL('https://hanami.example/') as typeof appPage.url;
	await render(RootLayoutTestHarness);
	const settings = page.getByRole('button', { name: 'Settings' });

	await expect.element(settings).toBeEnabled();
	await userEvent.click(settings);

	await expect.element(page.getByRole('dialog', { name: 'Settings' })).toBeVisible();
});
