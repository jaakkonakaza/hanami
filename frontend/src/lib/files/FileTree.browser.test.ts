import { expect, test } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import FileTreeTestHost from './file-tree-test-host.svelte';

test('repeated pointer activation toggles an active multi-submission file', async () => {
	await render(FileTreeTestHost);

	const file = page.getByRole('treeitem', { name: /versioned\.ts/ });
	const label = page.getByText('versioned.ts', { exact: true });

	await expect.element(file).toHaveAttribute('aria-expanded', 'true');
	await label.click();
	await expect.element(file).toHaveAttribute('aria-expanded', 'false');
	await label.click();
	await expect.element(file).toHaveAttribute('aria-expanded', 'true');
	expect(document.querySelectorAll('[role="treeitem"][data-selected]')).toHaveLength(1);
});

test('an open submission replaces its leading file icon with the close control', async () => {
	await render(FileTreeTestHost);

	const version = page.getByRole('treeitem', { name: /First submission/ }).element();
	const control = version.querySelector<HTMLButtonElement>('[data-tree-remove]');
	expect(control).not.toBeNull();
	expect(control?.querySelector('svg')?.getAttribute('width')).toBe('16');
	expect(control?.parentElement?.nextElementSibling?.textContent).toContain('First submission');
	expect(control?.parentElement?.getBoundingClientRect().width).toBe(16);
});

test('hidden open controls stay numeric and share the direct file control slot size', async () => {
	await render(FileTreeTestHost);

	const controls = Array.from(
		document.querySelectorAll<HTMLButtonElement>('button[data-open-count-display]')
	);
	const directFileControl = document.querySelector<HTMLButtonElement>('[data-tree-remove]');

	expect(controls.map((control) => control.textContent?.trim())).toEqual(['2', '1', '1']);
	expect(controls.every((control) => control.querySelector('svg') === null)).toBe(true);
	expect(directFileControl?.querySelector('svg')).not.toBeNull();
	expect(
		controls.every((control) => control.parentElement?.getBoundingClientRect().width === 16)
	).toBe(true);
	expect(directFileControl?.parentElement?.getBoundingClientRect().width).toBe(16);
});
