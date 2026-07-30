import { expect, test, vi } from 'vitest';
import { page, userEvent } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import GradingAnnotationRailTestHarness from './GradingAnnotationRailTestHarness.svelte';

test('keeps an empty grading draft mounted and focuses its rail editor', async () => {
	await render(GradingAnnotationRailTestHarness);

	expect(document.querySelector('[data-grading-annotation="GradingDraft"]')).not.toBeNull();
	await userEvent.click(page.getByRole('button', { name: 'Focus draft' }));
	await vi.waitFor(
		() => {
			expect(document.activeElement).toHaveAttribute('contenteditable', 'true');
			expect(document.activeElement?.closest('[data-grading-annotation]')).not.toBeNull();
		},
		{ timeout: 3_000 }
	);
	await userEvent.keyboard('The complete grading note');

	await expect.element(page.getByText('The complete grading note')).toBeInTheDocument();
	expect(document.activeElement?.closest('[data-grading-annotation]')).not.toBeNull();
});
