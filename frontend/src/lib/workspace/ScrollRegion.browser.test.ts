import { expect, test } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import ScrollRegionTestHarness from './ScrollRegionTestHarness.svelte';

test('scrolls its own content and publishes its node to descendants', async () => {
	const screen = await render(ScrollRegionTestHarness);
	const region = screen.container.querySelector<HTMLElement>('.region-under-test')!;

	expect(region.scrollHeight).toBeGreaterThan(region.clientHeight);

	region.scrollTop = 300;
	await expect.poll(() => region.scrollTop).toBe(300);

	await page.getByRole('button', { name: 'Probe' }).click();
	await expect.element(page.getByText('found')).toBeInTheDocument();
});
