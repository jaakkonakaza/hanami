import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import RubricRemovalFocusTestHarness from './RubricRemovalFocusTestHarness.svelte';

test('moves focus to the adjacent phrase after removing one', async () => {
	await render(RubricRemovalFocusTestHarness);
	const firstPhrase = document.querySelector<HTMLElement>('[data-phrase-id="first-phrase"]')!;
	const removeButton = firstPhrase.querySelector<HTMLButtonElement>(
		'button[title="Remove phrase"]'
	)!;

	removeButton.click();

	await vi.waitFor(() => {
		const nextTextarea = document.querySelector<HTMLTextAreaElement>(
			'[data-phrase-id="second-phrase"] textarea'
		);
		expect(document.activeElement).toBe(nextTextarea);
	});
});

test('moves focus to the adjacent category after removing one', async () => {
	await render(RubricRemovalFocusTestHarness);
	const firstCategory = document.querySelector<HTMLElement>('[data-category-id="first-category"]')!;
	const removeButton = firstCategory.querySelector<HTMLButtonElement>(
		'button[title="Remove category"]'
	)!;

	removeButton.click();

	await vi.waitFor(() => {
		const nextCategory = document.querySelector<HTMLButtonElement>(
			'[data-category-id="second-category"] [data-rubric-category-trigger]'
		);
		expect(document.activeElement).toBe(nextCategory);
	});
});
