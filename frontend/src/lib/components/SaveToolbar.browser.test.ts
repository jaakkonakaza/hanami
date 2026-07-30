import { expect, test } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import ManualSaveToolbarTestHost from './ManualSaveToolbarTestHost.svelte';

test('a reactive change enables manual-save actions without mutating state during render', async () => {
	await render(ManualSaveToolbarTestHost);

	await page.getByRole('button', { name: 'Edit value' }).click();

	await expect.element(page.getByRole('button', { name: 'Discard' })).toBeEnabled();
	await expect.element(page.getByRole('button', { name: 'Save changes' })).toBeEnabled();
});
