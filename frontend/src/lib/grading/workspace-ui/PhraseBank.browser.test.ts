import { expect, test, vi } from 'vitest';
import { page, userEvent } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import GradingPanelsStoryHarness from './GradingPanelsStoryHarness.svelte';

test('reveals Apply again when its phrase receives keyboard focus', async () => {
	await render(GradingPanelsStoryHarness, {
		surface: 'phrase-bank',
		variant: 'default'
	});

	const phrase = page.getByRole('button', {
		name: /The priority queue invariant is maintained/
	});
	const applyAgain = document.querySelector<HTMLButtonElement>('button[title="Apply again"]');
	expect(applyAgain).not.toBeNull();
	expect(applyAgain?.checkVisibility()).toBe(false);

	await phrase.click();
	await userEvent.keyboard('{Tab}');
	await vi.waitFor(() => expect(applyAgain?.checkVisibility()).toBe(true));
	expect(document.activeElement).toBe(applyAgain);
	const { width, height } = applyAgain!.getBoundingClientRect();
	expect(width).toBeGreaterThanOrEqual(40);
	expect(height).toBeGreaterThanOrEqual(40);
});
