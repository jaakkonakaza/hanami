import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page } from 'vitest/browser';
import CommentStoryHarness from './CommentStoryHarness.svelte';

async function finishEditorTransitions(editor: HTMLElement) {
	await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
	await Promise.all(editor.getAnimations({ subtree: true }).map((animation) => animation.finished));
	await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
}

async function waitForEditor(editor: { element(): HTMLElement | SVGElement }) {
	await vi.waitFor(
		() => {
			expect(document.querySelector('[data-editor-ready]')).not.toBeNull();
			expect(editor.element()).toHaveAttribute('contenteditable', 'true');
		},
		{ timeout: 5_000 }
	);
}

function resolveColor(value: string) {
	const probe = document.createElement('span');
	probe.style.backgroundColor = value;
	document.body.append(probe);
	const color = getComputedStyle(probe).backgroundColor;
	probe.remove();
	return color;
}

test('keeps its height and toolbar while the color picker is open', async () => {
	await page.viewport(960, 720);
	await render(CommentStoryHarness);

	const comment = document.querySelector<HTMLElement>('[data-annotation-id]')!;
	const editor = page.getByRole('textbox', { name: 'Write a comment…' });
	await waitForEditor(editor);
	const toolbar = document.querySelector<HTMLElement>('[data-editor-toolbar]')!;
	const toolbarSurface = toolbar.querySelector<HTMLElement>('[role="toolbar"]')!;
	const selectedAlignment = toolbar.querySelector<HTMLElement>(
		'[data-scope="radio-group"][data-part="item"][data-state="checked"]'
	)!;
	const alignmentIndicator = toolbar.querySelector<HTMLElement>(
		'[data-scope="radio-group"][data-part="indicator"]'
	)!;
	const unselectedAlignment = toolbar.querySelector<HTMLElement>(
		'[data-scope="radio-group"][data-part="item"][data-state="unchecked"]'
	)!;
	const formatItems = toolbar.querySelectorAll<HTMLElement>(
		'[data-scope="toggle-group"][data-part="item"]'
	);
	const unselectedFormat = toolbar.querySelector<HTMLElement>(
		'[data-scope="toggle-group"][data-part="item"][data-state="off"]'
	)!;
	const formatIcon = formatItems[0].querySelector<SVGElement>('svg')!;
	const mathButton = toolbar.querySelector<HTMLElement>('[data-editor-math]')!;
	const mathIcon = mathButton.querySelector<SVGElement>('svg')!;
	const editorRoot = toolbar.closest<HTMLElement>('[data-editor-ready]')!;
	expect(getComputedStyle(editorRoot).transitionProperty).toContain(
		'--comment-editor-padding-block'
	);
	expect(getComputedStyle(toolbarSurface).transitionProperty).toContain('opacity');
	expect(getComputedStyle(toolbarSurface).transitionProperty).toContain('translate');
	expect(alignmentIndicator).not.toBeNull();
	for (const item of formatItems) {
		expect(Number.parseFloat(getComputedStyle(item).borderRadius)).toBeGreaterThan(0);
		expect(getComputedStyle(item).transitionDuration).not.toBe('0s');
	}
	expect(mathIcon.getBoundingClientRect().width).toBeCloseTo(
		formatIcon.getBoundingClientRect().width,
		0
	);
	expect(mathIcon.getBoundingClientRect().height).toBeCloseTo(
		formatIcon.getBoundingClientRect().height,
		0
	);
	expect(toolbar.querySelector('[data-editor-toolbar-divider]')).not.toBeNull();
	await finishEditorTransitions(comment);
	const restingHeight = comment.getBoundingClientRect().height;

	const colorButton = page.getByRole('button', { name: 'Change comment color' });
	await colorButton.hover();
	await finishEditorTransitions(comment);
	expect(toolbar.getBoundingClientRect().height).toBeCloseTo(24, 0);
	expect(comment.getBoundingClientRect().height).toBeCloseTo(restingHeight, 0);

	await page.elementLocator(unselectedAlignment).hover();
	await finishEditorTransitions(comment);
	const hoveredBackground = getComputedStyle(unselectedAlignment).backgroundColor;
	expect(hoveredBackground).toBe(resolveColor('var(--color-surface-200-800)'));
	await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
	expect(getComputedStyle(unselectedAlignment).backgroundColor).toBe(hoveredBackground);
	await page.elementLocator(unselectedFormat).hover();
	await finishEditorTransitions(comment);
	expect(getComputedStyle(unselectedFormat).backgroundColor).toBe(hoveredBackground);
	await page.elementLocator(mathButton).hover();
	await finishEditorTransitions(comment);
	expect(getComputedStyle(mathButton).backgroundColor).toBe(hoveredBackground);

	const initialIndicatorLeft = alignmentIndicator.getBoundingClientRect().left;
	await page.elementLocator(unselectedAlignment).click();
	await vi.waitFor(() => expect(unselectedAlignment).toHaveAttribute('data-state', 'checked'));
	const indicatorStyle = getComputedStyle(alignmentIndicator);
	expect(indicatorStyle.transitionProperty).toContain('left');
	expect(Number.parseFloat(indicatorStyle.transitionDuration)).toBeGreaterThan(0);
	await finishEditorTransitions(comment);
	expect(alignmentIndicator.getBoundingClientRect().left).not.toBeCloseTo(initialIndicatorLeft, 0);
	expect(getComputedStyle(unselectedAlignment).backgroundColor).toBe('rgba(0, 0, 0, 0)');
	await page.elementLocator(selectedAlignment).click();
	await vi.waitFor(() => expect(selectedAlignment).toHaveAttribute('data-state', 'checked'));
	await finishEditorTransitions(comment);
	expect(alignmentIndicator.getBoundingClientRect().left).toBeCloseTo(initialIndicatorLeft, 0);

	editor.element().focus();
	await finishEditorTransitions(comment);
	expect(toolbar.getBoundingClientRect().height).toBeCloseTo(24, 0);
	expect(comment.getBoundingClientRect().height).toBeCloseTo(restingHeight, 0);

	colorButton.element().focus();
	await finishEditorTransitions(comment);
	expect(toolbar.getBoundingClientRect().height).toBeCloseTo(24, 0);

	await colorButton.click();
	await finishEditorTransitions(comment);
	await expect.element(page.getByRole('menu')).toBeVisible();
	expect(toolbar.getBoundingClientRect().height).toBeCloseTo(24, 0);
	expect(comment.getBoundingClientRect().height).toBeCloseTo(restingHeight, 0);

	await colorButton.unhover();
	document.body.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
	await expect.element(page.getByRole('menu')).not.toBeInTheDocument();
	await vi.waitFor(() => expect(editorRoot).not.toHaveAttribute('data-toolbar-open'));
	await finishEditorTransitions(comment);
	expect(getComputedStyle(editor.element()).paddingTop).toBe('4px');
	expect(getComputedStyle(editor.element()).paddingBottom).toBe('4px');
	expect(comment.getBoundingClientRect().height).toBeCloseTo(restingHeight, 0);
});

test('keeps narrow-viewport controls inside the toolbar without moving the comment', async () => {
	await page.viewport(390, 844);
	await render(CommentStoryHarness);

	const comment = document.querySelector<HTMLElement>('[data-annotation-id]')!;
	const editor = page.getByRole('textbox', { name: 'Write a comment…' });
	await waitForEditor(editor);
	const toolbar = document.querySelector<HTMLElement>('[data-editor-toolbar]')!;
	const toolbarSurface = toolbar.querySelector<HTMLElement>('[role="toolbar"]')!;
	const colorButton = page.getByRole('button', { name: 'Change comment color' });
	const actionsButton = page.getByRole('button', { name: 'Comment actions' });

	await finishEditorTransitions(comment);
	const restingHeight = comment.getBoundingClientRect().height;

	for (const button of [colorButton.element(), actionsButton.element()]) {
		expect(button.getBoundingClientRect().width).toBeGreaterThanOrEqual(24);
		expect(button.getBoundingClientRect().height).toBeGreaterThanOrEqual(24);
	}

	editor.element().focus();
	await finishEditorTransitions(comment);
	expect(toolbar.getBoundingClientRect().height).toBeCloseTo(24, 0);
	expect(comment.getBoundingClientRect().height).toBeCloseTo(restingHeight, 0);

	for (const button of Array.from(
		toolbarSurface.querySelectorAll<HTMLElement>(
			'button, [data-scope="radio-group"][data-part="item"], [data-scope="toggle-group"][data-part="item"]'
		)
	).filter((button) => button.getBoundingClientRect().width > 0)) {
		expect(button.getBoundingClientRect().width).toBeGreaterThanOrEqual(24);
		expect(button.getBoundingClientRect().height).toBeGreaterThanOrEqual(24);
		expect(button.getBoundingClientRect().right).toBeLessThanOrEqual(
			toolbarSurface.getBoundingClientRect().right + 1
		);
	}
	expect(getComputedStyle(toolbarSurface).overflowX).toBe('hidden');
	expect(toolbarSurface.scrollWidth).toBeLessThanOrEqual(toolbarSurface.clientWidth);
	await expect.element(page.getByRole('button', { name: 'Bold' })).toBeVisible();
	await expect.element(page.getByRole('button', { name: 'Insert math' })).toBeVisible();

	await colorButton.click();
	await finishEditorTransitions(comment);
	await expect.element(page.getByRole('menu')).toBeVisible();
	expect(toolbar.getBoundingClientRect().height).toBeCloseTo(24, 0);
	expect(comment.getBoundingClientRect().height).toBeCloseTo(restingHeight, 0);
});
