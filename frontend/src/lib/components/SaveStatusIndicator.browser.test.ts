import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import SaveStatusIndicatorStoryHarness from './SaveStatusIndicatorStoryHarness.svelte';

test('does not carry the previous editor timestamp across a keyed remount', async () => {
	const first = await render(SaveStatusIndicatorStoryHarness, { status: 'idle' });
	await first.rerender({ status: 'saved' });

	await vi.waitFor(() => {
		expect(page.getByRole('status').element().getAttribute('aria-label')).toMatch(/^Saved /);
	});

	await first.unmount();
	await render(SaveStatusIndicatorStoryHarness, { status: 'idle' });

	await expect
		.element(page.getByRole('status'))
		.toHaveAttribute('aria-label', 'Changes are saved automatically');
});

test('labels a revision conflict distinctly from a save failure', async () => {
	await render(SaveStatusIndicatorStoryHarness, { status: 'conflict' });

	await expect.element(page.getByRole('status')).toHaveAttribute('aria-label', 'Changed elsewhere');
});
