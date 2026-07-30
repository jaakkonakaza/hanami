import { expect, test } from 'vitest';
import { page } from 'vitest/browser';
import { render } from 'vitest-browser-svelte';
import AnnotationRailTestHarness from './AnnotationRailTestHarness.svelte';
import AnnotationRailScrollHarness from './AnnotationRailScrollHarness.svelte';

test('renders concrete entry fields and focuses the latest keyed entry value', async () => {
	await render(AnnotationRailTestHarness);
	await expect.element(page.getByText('First', { exact: true }).first()).toBeInTheDocument();

	await page.getByRole('button', { name: 'Replace' }).click();
	await expect.element(page.getByText('Updated', { exact: true }).first()).toBeInTheDocument();
	await page.getByRole('button', { name: 'Focus entry' }).click();

	await expect.element(page.getByText('updated', { exact: true })).toBeInTheDocument();
});

test('moves between comment editors from their caret boundaries', async () => {
	await render(AnnotationRailTestHarness);
	const first = page.getByRole('textbox', { name: 'Editor First' }).element();
	const second = page.getByRole('textbox', { name: 'Editor Second' }).element();

	const placeCaret = (editor: Element, atEnd: boolean) => {
		const range = document.createRange();
		range.selectNodeContents(editor);
		range.collapse(!atEnd);
		const selection = window.getSelection()!;
		selection.removeAllRanges();
		selection.addRange(range);
		(editor as HTMLElement).focus();
	};

	placeCaret(first, true);
	first.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
	await expect.element(page.getByText('second-start', { exact: true })).toBeInTheDocument();

	placeCaret(second, false);
	second.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp', bubbles: true }));
	await expect.element(page.getByText('first-end', { exact: true })).toBeInTheDocument();
});

test('follows the source pane so the rail stays level with the annotations on screen', async () => {
	const screen = await render(AnnotationRailScrollHarness);
	const pane = screen.container.querySelector<HTMLElement>('[data-testid="source-pane"]')!;
	const rail = screen.container.querySelector<HTMLElement>('.rail-under-test')!;

	await expect.poll(() => rail.scrollTop).toBe(0);

	pane.scrollTop = 1800;
	await expect.poll(() => rail.scrollTop).toBeGreaterThan(0);
	const alignedToLastAnnotations = rail.scrollTop;

	pane.scrollTop = 0;
	await expect.poll(() => rail.scrollTop).toBeLessThan(alignedToLastAnnotations);
});

test('leaves the rail alone while the reader scrolls the rail itself', async () => {
	const screen = await render(AnnotationRailScrollHarness);
	const rail = screen.container.querySelector<HTMLElement>('.rail-under-test')!;

	rail.scrollTop = 240;
	await expect.poll(() => rail.scrollTop).toBe(240);
});

test('hovering a comment marks its annotation active on both sides', async () => {
	const screen = await render(AnnotationRailScrollHarness);
	const entry = screen.container.querySelector<HTMLElement>('[data-annotation-rail-entry="b"]')!;

	expect(entry.className).not.toContain('border-primary');

	entry.dispatchEvent(new MouseEvent('mouseenter'));
	await expect.poll(() => entry.className.includes('border-primary')).toBe(true);

	entry.dispatchEvent(new MouseEvent('mouseleave'));
	await expect.poll(() => entry.className.includes('border-primary')).toBe(false);
});
