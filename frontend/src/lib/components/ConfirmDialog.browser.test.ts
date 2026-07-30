import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import ConfirmDialogTestHost from './confirm-dialog-test-host.svelte';

test('cancel restores focus to the persistent trigger', async () => {
	await render(ConfirmDialogTestHost);
	const trigger = page.getByRole('button', { name: 'Delete item' });

	await trigger.click();
	await page.getByRole('button', { name: 'Cancel' }).click();
	await expect.element(page.getByTestId('dialog-state')).toHaveTextContent('closed');
	await vi.waitFor(() => expect(document.activeElement).toBe(trigger.element()));
});

test('busy confirmations ignore Escape until the operation finishes', async () => {
	await render(ConfirmDialogTestHost, { props: { busy: true } });
	await page.getByRole('button', { name: 'Delete item' }).click();

	await userEvent.keyboard('{Escape}');
	await expect.element(page.getByTestId('dialog-state')).toHaveTextContent('open');
	await expect.element(page.getByRole('button', { name: 'Cancel' })).toBeDisabled();
	await expect.element(page.getByRole('button', { name: 'Delete' })).toBeDisabled();
});

test('Enter invokes the enabled default action', async () => {
	const onconfirm = vi.fn();
	await render(ConfirmDialogTestHost, { props: { onconfirm } });
	await page.getByRole('button', { name: 'Delete item' }).click();

	await userEvent.keyboard('{Enter}');
	expect(onconfirm).toHaveBeenCalledOnce();
});

test('Enter remains available for multiline editing', async () => {
	const onconfirm = vi.fn();
	await render(ConfirmDialogTestHost, { props: { onconfirm, withTextarea: true } });
	await page.getByRole('button', { name: 'Delete item' }).click();
	await page.getByRole('textbox', { name: 'Details' }).click();

	await userEvent.keyboard('First line{Enter}Second line');
	expect(onconfirm).not.toHaveBeenCalled();
	await expect
		.element(page.getByRole('textbox', { name: 'Details' }))
		.toHaveValue('First line\nSecond line');
});

test.each([
	['comboboxes', { withCombobox: true }, 'combobox', 'Option'],
	['contenteditable fields', { withContenteditable: true }, 'textbox', 'Comment']
] as const)('Enter remains available for %s', async (_name, props, role, accessibleName) => {
	const onconfirm = vi.fn();
	await render(ConfirmDialogTestHost, { props: { onconfirm, ...props } });
	await page.getByRole('button', { name: 'Delete item' }).click();
	await page.getByRole(role, { name: accessibleName }).click();

	await userEvent.keyboard('{Enter}');
	expect(onconfirm).not.toHaveBeenCalled();
});
