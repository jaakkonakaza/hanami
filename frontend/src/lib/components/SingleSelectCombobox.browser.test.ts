import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import SingleSelectCombobox from './SingleSelectCombobox.svelte';

test('exposes its hidden label and reports a selected option', async () => {
	const onchange = vi.fn();
	await render(SingleSelectCombobox, {
		props: {
			label: 'Assignee: Ada Lovelace',
			labelHidden: true,
			placeholder: 'Unassigned',
			options: [
				{ value: 'unassigned', label: 'Unassigned' },
				{ value: '7', label: 'Grace Hopper (en)' }
			],
			value: 'unassigned',
			onchange
		}
	});

	const input = page.getByRole('combobox', { name: 'Assignee: Ada Lovelace' });
	await expect.element(input).toHaveValue('Unassigned');
	await input.click();
	await expect.element(page.getByRole('option', { name: 'Unassigned' })).toBeVisible();
	await expect.element(page.getByRole('option', { name: 'Grace Hopper (en)' })).toBeVisible();
	await page.getByRole('option', { name: 'Grace Hopper (en)' }).click();

	expect(onchange).toHaveBeenCalledWith('7');
});
