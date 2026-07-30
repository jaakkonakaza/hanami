import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import TagVisibilityToggleList from './TagVisibilityToggleList.svelte';

const tags = [
	{
		slug: 'en',
		name: 'English',
		description: 'English graders',
		color: '#1e88e5',
		fontWhite: true
	},
	{
		slug: 'fi',
		name: 'Finnish',
		description: '',
		color: '#43a047',
		fontWhite: false
	}
];

test('shows all tags and toggles visibility without a dropdown', async () => {
	const onValueChange = vi.fn();
	await render(TagVisibilityToggleList, {
		props: {
			tags,
			value: ['en'],
			enableLabel: (name) => `Show ${name}`,
			disableLabel: (name) => `Hide ${name}`,
			onValueChange
		}
	});

	await expect
		.element(page.getByRole('button', { name: 'Hide English' }))
		.toHaveAttribute('aria-pressed', 'true');
	const finnish = page.getByRole('button', { name: 'Show Finnish' });
	await expect.element(finnish).toHaveAttribute('aria-pressed', 'false');
	await finnish.click();

	expect(onValueChange).toHaveBeenCalledWith(['en', 'fi']);
	await expect
		.element(page.getByRole('button', { name: 'Hide Finnish' }))
		.toHaveAttribute('aria-pressed', 'true');
});

test('keeps the current state when the parent rejects a destructive toggle', async () => {
	const onValueChange = vi.fn(() => false);
	await render(TagVisibilityToggleList, {
		props: {
			tags,
			value: ['en'],
			enableLabel: (name) => `Show ${name}`,
			disableLabel: (name) => `Hide ${name}`,
			onValueChange
		}
	});

	await page.getByRole('button', { name: 'Hide English' }).click();
	expect(onValueChange).toHaveBeenCalledWith([]);
	await expect
		.element(page.getByRole('button', { name: 'Hide English' }))
		.toHaveAttribute('aria-pressed', 'true');
});
