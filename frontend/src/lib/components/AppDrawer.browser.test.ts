import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import AppDrawerTestHarness from './AppDrawerTestHarness.svelte';

test('closing restores focus to the trigger', async () => {
	await render(AppDrawerTestHarness);
	const trigger = page.getByRole('button', { name: 'Open drawer' });

	await trigger.click();
	await page.getByRole('button', { name: 'Close' }).click();

	await expect.element(page.getByTestId('drawer-state')).toHaveTextContent('closed');
	await vi.waitFor(() => expect(document.activeElement).toBe(trigger.element()));
});

test('unmounting an open drawer does not read destroyed reactive state', async () => {
	const warning = vi.spyOn(console, 'warn');
	const view = await render(AppDrawerTestHarness);

	await page.getByRole('button', { name: 'Open drawer' }).click();
	await expect.element(page.getByRole('dialog', { name: 'Test drawer' })).toBeVisible();
	await view.unmount();

	expect(warning.mock.calls.some((call) => String(call[0]).includes('derived_inert'))).toBe(false);
});
