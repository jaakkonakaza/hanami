import { afterEach, expect, test } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import DocumentViewStoryHarness from './DocumentViewStoryHarness.svelte';

afterEach(() => {
	history.replaceState(null, '', `${location.pathname}${location.search}`);
});

test('deep links select the file containing the target annotation', async () => {
	await page.viewport(1200, 800);
	history.replaceState(null, '', `${location.pathname}${location.search}#a-ImageNote001`);
	await render(DocumentViewStoryHarness);

	await expect
		.element(page.getByRole('treeitem', { name: /architecture\.svg/ }))
		.toHaveAttribute('aria-selected', 'true');
});
