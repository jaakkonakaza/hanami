import { expect, test } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import StudentFeedbackInspectorTestHarness from './StudentFeedbackInspectorTestHarness.svelte';

test('uses the workspace file panel to navigate student feedback', async () => {
	await page.viewport(1200, 800);
	await render(StudentFeedbackInspectorTestHarness);

	const leftPane = document.querySelector<HTMLElement>('#left-pane');
	expect(leftPane).not.toBeNull();
	expect(getComputedStyle(leftPane!).display).not.toBe('none');
	await page.getByText('src', { exact: true }).click();
	await page.getByRole('treeitem', { name: /utils\.ts/ }).click();
	await expect
		.element(page.getByTestId('active-file'))
		.toHaveTextContent('1/module/src%2Futils.ts@100:500');
});

test('opens the same file navigation in a drawer on mobile', async () => {
	await page.viewport(390, 844);
	await render(StudentFeedbackInspectorTestHarness);

	const leftPane = document.querySelector<HTMLElement>('#left-pane');
	expect(leftPane).not.toBeNull();
	expect(getComputedStyle(leftPane!).display).toBe('none');
	document.querySelector<HTMLButtonElement>('[data-student-files-mobile]')?.click();
	const dialog = page.getByRole('dialog', { name: 'Files' });
	await expect.element(dialog).toBeVisible();
	await dialog.getByText('src', { exact: true }).click();
	await dialog.getByRole('treeitem', { name: /utils\.ts/ }).click();
	await expect.element(dialog).not.toBeInTheDocument();
	await expect
		.element(page.getByTestId('active-file'))
		.toHaveTextContent('1/module/src%2Futils.ts@100:500');
});
