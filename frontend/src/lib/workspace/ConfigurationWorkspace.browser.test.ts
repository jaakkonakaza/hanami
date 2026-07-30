import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import ConfigurationWorkspaceTestHarness from './ConfigurationWorkspaceTestHarness.svelte';

test('keeps the split workspace pinned to its scrollport when form content grows', async () => {
	await page.viewport(1280, 800);
	await render(ConfigurationWorkspaceTestHarness);

	const routeScroller = page.getByTestId('route-scroll-region').element();
	const formPanel = document.querySelector<HTMLElement>('#test-settings-form')!;
	const formScroller = formPanel.querySelector<HTMLElement>('[data-scroll-region]')!;
	const editorPanel = document.querySelector<HTMLElement>('#test-settings-editor')!;
	const initialHeight = formScroller.clientHeight;

	await page.getByRole('button', { name: 'Toggle extra settings' }).click();
	await vi.waitFor(() => expect(formScroller.scrollHeight).toBeGreaterThan(initialHeight));

	const routeRect = routeScroller.getBoundingClientRect();
	const editorRect = editorPanel.getBoundingClientRect();
	const footerRect = page.getByTestId('editor-footer').element().getBoundingClientRect();

	expect(formScroller.clientHeight).toBe(initialHeight);
	expect(routeScroller.scrollHeight).toBe(routeScroller.clientHeight);
	expect(editorRect.bottom).toBeCloseTo(routeRect.bottom, 0);
	expect(footerRect.bottom).toBeLessThanOrEqual(routeRect.bottom + 1);
	expect(footerRect.top).toBeGreaterThan(routeRect.top);
});
