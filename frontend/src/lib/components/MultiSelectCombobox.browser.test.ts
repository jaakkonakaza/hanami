import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import MultiselectTestHost from './multiselect-test-host.svelte';

test('selects an option with keyboard from the combobox', async () => {
	await render(MultiselectTestHost);

	const input = page.getByRole('combobox', { name: 'Languages' });
	await input.click();
	await userEvent.keyboard('fi');
	await userEvent.keyboard('{ArrowDown}');
	await userEvent.keyboard('{Enter}');

	await vi.waitFor(async () => {
		await expect.element(page.getByTestId('selected-values')).toHaveTextContent('fi');
	});
	await expect.element(page.getByTestId('selected-count')).toHaveTextContent('1');
	await userEvent.keyboard('{Escape}');
});

test('finds and selects an option by its description text', async () => {
	await render(MultiselectTestHost);

	const input = page.getByRole('combobox', { name: 'Languages' });
	await input.click();
	await userEvent.keyboard('instruction');

	await expect.element(page.getByText('Primary instruction language')).toBeVisible();
	await expect.element(page.getByText('Finnish')).not.toBeInTheDocument();
	await userEvent.keyboard('{ArrowDown}');
	await userEvent.keyboard('{Enter}');

	await vi.waitFor(async () => {
		await expect.element(page.getByTestId('selected-values')).toHaveTextContent('en');
	});
});

test('removes a selected chip', async () => {
	await render(MultiselectTestHost, { props: { initial: ['en', 'fi'] } });

	await page.getByRole('button', { name: 'Remove English' }).click();
	await expect.element(page.getByTestId('selected-values')).toHaveTextContent('fi');
	await expect.element(page.getByTestId('selected-count')).toHaveTextContent('1');
});

test('explains empty results and accepts a valid custom option', async () => {
	await render(MultiselectTestHost, { props: { initial: ['en'], allowCustomValue: true } });

	const input = page.getByRole('combobox', { name: 'Languages' });
	await input.click();
	await userEvent.keyboard('no');
	await expect.element(page.getByRole('status')).toHaveTextContent('Press Enter to add no');
	await userEvent.keyboard('{Enter}');

	await vi.waitFor(async () => {
		await expect.element(page.getByTestId('selected-values')).toHaveTextContent('en,no');
	});
});

test('keeps the final required selection', async () => {
	await render(MultiselectTestHost, { props: { initial: ['en'], minimumSelected: 1 } });
	await expect.element(page.getByRole('button', { name: 'Remove English' })).toBeDisabled();
});
