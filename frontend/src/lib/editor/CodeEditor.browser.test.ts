import { expect, test, vi } from 'vitest';
import { page, userEvent } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import CodeEditor from './CodeEditor.svelte';

test('edits code and reports the complete document', async () => {
	const onCodeChange = vi.fn();
	await render(CodeEditor, {
		props: {
			code: '{"enabled": true}',
			language: 'json',
			label: 'Configuration code',
			onCodeChange
		}
	});

	const editor = page.getByRole('textbox', { name: 'Configuration code' });
	await editor.fill('{"enabled": false}');
	expect(onCodeChange).toHaveBeenLastCalledWith('{"enabled": false}');
	expect(getComputedStyle(document.querySelector('.cm-scroller')!).fontFamily).toContain('DM Mono');
	expect(Number.parseFloat(getComputedStyle(document.querySelector('.cm-editor')!).fontSize)).toBe(
		14
	);
	expect(getComputedStyle(document.querySelector('.cm-gutters')!).borderRightWidth).toBe('0px');
	expect(
		Number.parseFloat(
			getComputedStyle(document.querySelector('.cm-lineNumbers .cm-gutterElement')!).minWidth
		)
	).toBeGreaterThan(40);
});

test('applies external document updates without reporting them as user edits', async () => {
	const onCodeChange = vi.fn();
	const view = await render(CodeEditor, {
		code: '{"enabled": true}',
		language: 'json',
		label: 'Configuration code',
		onCodeChange
	});

	await view.rerender({
		code: '{"enabled": false}',
		language: 'json',
		label: 'Configuration code',
		onCodeChange
	});

	await expect
		.element(page.getByRole('textbox', { name: 'Configuration code' }))
		.toHaveTextContent('{"enabled": false}');
	expect(onCodeChange).not.toHaveBeenCalled();
});

test('shows diagnostic squiggles with a hover explanation', async () => {
	await render(CodeEditor, {
		props: {
			code: '{"enabled": }',
			language: 'json',
			label: 'Configuration code',
			diagnostics: [
				{ from: 12, to: 13, message: 'Expected a JSON value.', severity: 'error' as const }
			],
			onCodeChange: vi.fn()
		}
	});

	const squiggle = await vi.waitFor(() => {
		const marker = document.querySelector<HTMLElement>('.cm-lintRange-error');
		expect(marker).not.toBeNull();
		return marker;
	});
	const bounds = squiggle!.getBoundingClientRect();
	squiggle!.dispatchEvent(
		new MouseEvent('mousemove', {
			bubbles: true,
			clientX: bounds.left + bounds.width / 2,
			clientY: bounds.top + bounds.height / 2
		})
	);
	await expect.element(page.getByText('Expected a JSON value.')).toBeVisible();
	const tooltip = document.querySelector<HTMLElement>('.cm-tooltip')!;
	const diagnostic = document.querySelector<HTMLElement>('.cm-diagnostic')!;
	expect(getComputedStyle(tooltip).borderRadius).toBe('12px');
	expect(getComputedStyle(tooltip).fontFamily).toContain('DM Sans');
	expect(getComputedStyle(diagnostic).borderLeftWidth).toBe('0px');
	expect(getComputedStyle(diagnostic).borderRadius).toBe('8px');
});

test('offers schema-aware JSON completions', async () => {
	await render(CodeEditor, {
		props: {
			code: '{\n  "li',
			language: 'json',
			label: 'Configuration code',
			completionSchema: {
				type: 'object' as const,
				properties: {
					listed: { type: 'boolean' as const }
				}
			},
			onCodeChange: vi.fn()
		}
	});

	const editor = page.getByRole('textbox', { name: 'Configuration code' });
	await editor.click();
	await userEvent.keyboard('{Control>}{Space}{/Control}');
	const listedOption = page.getByRole('option', { name: 'listed' });
	await expect.element(listedOption).toBeVisible();
	const completionPopup = document.querySelector<HTMLElement>('.cm-tooltip-autocomplete')!;
	const selectedOption = completionPopup.querySelector<HTMLElement>('li[aria-selected]')!;
	expect(getComputedStyle(completionPopup).borderRadius).toBe('12px');
	expect(getComputedStyle(completionPopup.querySelector('ul')!).fontFamily).toContain('DM Sans');
	expect(getComputedStyle(selectedOption).borderRadius).toBe('8px');
	expect(getComputedStyle(completionPopup.querySelector('.cm-completionIcon')!).display).toBe(
		'none'
	);
	await listedOption.click();
	await expect.element(editor).toHaveTextContent('"listed": false');
});
