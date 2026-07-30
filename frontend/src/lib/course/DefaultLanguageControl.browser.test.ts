import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import DefaultLanguageControl from './DefaultLanguageControl.svelte';

test('reports a changed default language', async () => {
	const onValueChange = vi.fn();
	await render(DefaultLanguageControl, {
		props: {
			id: 'default-language-test',
			label: 'Default language',
			hint: 'Used for feedback.',
			languages: ['en', 'fi'],
			value: 'en',
			onValueChange
		}
	});

	await expect.element(page.getByRole('radio', { name: 'en' })).toBeChecked();
	(page.getByRole('radio', { name: 'fi' }).element() as HTMLInputElement).click();
	expect(onValueChange).toHaveBeenCalledWith('fi');
});
