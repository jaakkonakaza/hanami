import { render } from 'svelte/server';
import { describe, expect, it } from 'vitest';
import AppStateSsrTestHarness from './AppStateSsrTestHarness.svelte';
import { CommentEditorPreferences } from './comment-editor-preferences.svelte';
import { SaveStatusState } from './save-status.svelte';
import { ThemeState } from './theme.svelte';
import { ToastState } from './toast.svelte';

describe('app state contexts', () => {
	it('isolates state between concurrent server renders', async () => {
		const [first, second] = await Promise.all([
			Promise.resolve(
				render(AppStateSsrTestHarness, {
					props: { save: 'saving', mode: 'dark', markdownMode: true }
				})
			),
			Promise.resolve(
				render(AppStateSsrTestHarness, {
					props: { save: 'error', mode: 'light', markdownMode: false }
				})
			)
		]);

		expect(first.body).toContain('<output>saving:dark:true</output>');
		expect(second.body).toContain('<output>error:light:false</output>');
	});

	it('creates independent values for each app context', () => {
		const first = {
			commentEditor: new CommentEditorPreferences(),
			save: new SaveStatusState(),
			theme: new ThemeState(),
			toast: new ToastState()
		};
		const second = {
			commentEditor: new CommentEditorPreferences(),
			save: new SaveStatusState(),
			theme: new ThemeState(),
			toast: new ToastState()
		};

		first.save.value = 'saving';
		first.theme.mode = 'dark';
		first.commentEditor.markdownMode = true;
		expect(second.save.value).toBe('idle');
		expect(second.theme.mode).toBe('system');
		expect(second.commentEditor.markdownMode).toBe(false);
		expect(first.toast.toaster).not.toBe(second.toast.toaster);
	});
});
