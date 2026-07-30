import { expect, test } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import ConfigurationEditorPanelTestHarness from './ConfigurationEditorPanelTestHarness.svelte';

test('preserves invalid editor text across form changes and remounts', async () => {
	await render(ConfigurationEditorPanelTestHarness);
	const editor = page.getByRole('textbox', { name: 'Configuration' });
	await editor.fill('{');

	await page.getByRole('button', { name: 'Unmount editor' }).click();
	await page.getByRole('button', { name: 'Change form' }).click();
	await page.getByRole('button', { name: 'Remount editor' }).click();
	await expect.element(page.getByRole('textbox', { name: 'Configuration' })).toHaveTextContent('{');
	await expect.element(page.getByText('Form and code changed')).toBeVisible();
});

test('rebases the unsaved indicator when the surrounding model is saved', async () => {
	await render(ConfigurationEditorPanelTestHarness);
	const editor = page.getByRole('textbox', { name: 'Configuration' });
	await editor.fill('{"name": "Edited"}');
	await expect.element(page.getByText('Unsaved changes')).toBeVisible();

	await page.getByRole('button', { name: 'Mark saved' }).click();
	await expect.element(page.getByText('Unsaved changes')).not.toBeInTheDocument();
	await expect.element(editor).toHaveTextContent('{"name":"Edited"}');
});

test('detects a backing model change while a save-only editor is unmounted', async () => {
	await render(ConfigurationEditorPanelTestHarness, { props: { saveOnly: true } });
	const editor = page.getByRole('textbox', { name: 'Configuration' });
	await editor.fill('{"name":"Code edit"}');

	await page.getByRole('button', { name: 'Unmount editor' }).click();
	await page.getByRole('button', { name: 'Change form' }).click();
	await page.getByRole('button', { name: 'Remount editor' }).click();

	await expect.element(page.getByText('Form and code changed')).toBeVisible();
	await expect.element(page.getByRole('button', { name: 'Save', exact: true })).toBeDisabled();
});
