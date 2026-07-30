import { expect, test } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import type { LineData } from './highlight-model';
import CodeBlock from './CodeBlock.svelte';
import { codeSelection } from './codeblock-selection';

const lines: LineData = {
	paletteId: 'template-collapse-test',
	palette: [
		{
			colorLight: '#1f2328',
			colorDark: '#e6edf3',
			colorGithubLight: undefined,
			colorGithubDark: undefined,
			colorCatppuccinLatte: undefined,
			colorCatppuccinMocha: undefined
		}
	],
	lines: [
		'before template with a deliberately long line that forces the code block to scroll horizontally',
		'',
		'first template line',
		'hidden second line',
		'hidden third line',
		'last template line',
		'   ',
		'after template'
	].map((text, index) => ({
		line: index + 1,
		isTemplate: index > 0 && index < 7,
		tokens: [{ text, style: 0 }]
	}))
};

test('collapsed template blocks can be expanded and collapsed again', async () => {
	const view = await render(CodeBlock, {
		props: {
			lines,
			annotations: [],
			fileKey: 'first.py',
			collapseTemplateBlocks: true
		}
	});

	await expect.element(page.getByText('first template line')).toBeVisible();
	await expect.element(page.getByText('last template line')).toBeVisible();
	await expect.element(page.getByText('hidden second line')).not.toBeInTheDocument();
	expect(document.querySelector('[data-line="2"]')).toBeNull();
	expect(document.querySelector('[data-line="3"]')).not.toBeNull();
	expect(document.querySelector('[data-line="6"]')).not.toBeNull();
	expect(document.querySelector('[data-line="7"]')).toBeNull();

	const templateButton = document.querySelector<HTMLButtonElement>('button.template-label')!;
	const templateGap = document.querySelector<HTMLElement>('.template-gap')!;
	const templateGapButton = document.querySelector<HTMLButtonElement>(
		'button[data-template-control="gap"]'
	)!;
	const templateGapLabel = templateGapButton.querySelector<HTMLElement>('.template-gap-label')!;
	const code = document.querySelector<HTMLElement>('.code-block code')!;
	const codeWrapper = document.querySelector<HTMLElement>('.code-wrapper')!;
	const codeblockRoot = document.querySelector<HTMLElement>('.codeblock-root')!;
	const firstVisibleLine = document.querySelector<HTMLElement>('[data-line="3"]')!;
	const codeLineHeight = Number.parseFloat(
		getComputedStyle(document.querySelector<HTMLPreElement>('.code-block')!).lineHeight
	);
	codeblockRoot.style.width = '20rem';
	expect(templateButton.getAttribute('aria-expanded')).toBe('false');
	expect(templateButton.tabIndex).toBe(-1);
	expect(templateButton.dataset.label).toBe('Template');
	expect(templateGapButton.tabIndex).toBe(-1);
	expect(templateGapButton.dataset.label).toBe('4 hidden lines');
	expect(templateGapLabel.textContent).toBe('4 hidden lines');
	expect(code.textContent).not.toContain('Template');
	expect(code.textContent).not.toContain('hidden lines');
	expect(templateButton.querySelector('svg')?.classList.contains('-rotate-90')).toBe(true);
	expect(getComputedStyle(templateButton).borderTopColor).toBe('rgba(0, 0, 0, 0)');
	expect(getComputedStyle(templateButton).backgroundClip).toBe('padding-box');
	expect(getComputedStyle(templateButton).position).toBe('absolute');
	expect(getComputedStyle(templateGapButton).position).toBe('absolute');
	expect(getComputedStyle(templateGap, '::before').content).toContain('…');
	expect(
		Math.abs(
			templateButton.getBoundingClientRect().top - firstVisibleLine.getBoundingClientRect().top
		)
	).toBeLessThanOrEqual(1);
	const templateBlock = document.querySelector<HTMLElement>('.template-block')!;
	expect(getComputedStyle(templateButton).borderTopRightRadius).toBe(
		getComputedStyle(templateBlock).borderTopRightRadius
	);
	expect(templateButton.getBoundingClientRect().right).toBeCloseTo(
		templateBlock.getBoundingClientRect().right,
		1
	);
	expect(Number(getComputedStyle(templateBlock.parentElement!).zIndex)).toBeGreaterThan(
		Number(getComputedStyle(codeWrapper).zIndex)
	);
	expect(getComputedStyle(templateBlock).backgroundColor).not.toBe('rgba(0, 0, 0, 0)');
	expect(templateGap.getBoundingClientRect().height).toBeCloseTo(codeLineHeight, 1);
	expect(codeWrapper.scrollWidth).toBeGreaterThan(codeWrapper.clientWidth);
	const templateRightBeforeScroll = templateButton.getBoundingClientRect().right;
	const gapCenterBeforeScroll =
		(templateGapLabel.getBoundingClientRect().left +
			templateGapLabel.getBoundingClientRect().right) /
		2;
	const blockCenter =
		(templateBlock.getBoundingClientRect().left + templateBlock.getBoundingClientRect().right) / 2;
	expect(gapCenterBeforeScroll).toBeCloseTo(blockCenter, 1);
	expect(templateGapButton.getBoundingClientRect().left).toBeCloseTo(
		codeblockRoot.getBoundingClientRect().left,
		1
	);
	codeWrapper.scrollLeft = 100;
	await new Promise<void>((resolve) => requestAnimationFrame(() => resolve()));
	expect(templateButton.getBoundingClientRect().right).toBeCloseTo(templateRightBeforeScroll, 1);
	const gapCenterAfterScroll =
		(templateGapLabel.getBoundingClientRect().left +
			templateGapLabel.getBoundingClientRect().right) /
		2;
	expect(gapCenterAfterScroll).toBeCloseTo(blockCenter, 1);

	const range = document.createRange();
	range.selectNodeContents(firstVisibleLine);
	window.getSelection()!.removeAllRanges();
	window.getSelection()!.addRange(range);
	expect(
		codeSelection(
			code,
			lines.lines.map((line) => line.tokens[0].text.length)
		)
	).toEqual({
		startLine: 3,
		startColumn: 1,
		endLine: 3,
		endColumn: 'first template line'.length + 1
	});

	const pre = document.querySelector<HTMLElement>('pre.code-block')!;
	pre.focus();
	window.getSelection()!.collapse(firstVisibleLine.querySelector('.token')!.firstChild!, 0);
	await userEvent.keyboard('{ArrowDown}');
	expect(document.activeElement).toBe(templateGapButton);
	await userEvent.keyboard('{Enter}');
	await expect.element(page.getByText('hidden second line')).toBeVisible();
	const collapseButton = page.getByRole('button', {
		name: 'Collapse template block'
	});
	await expect.element(collapseButton).toHaveAttribute('aria-expanded', 'true');
	expect(document.activeElement).toBe(collapseButton.element());
	expect(document.querySelector('.template-label svg')?.classList.contains('-rotate-90')).toBe(
		false
	);

	pre.focus();
	window.getSelection()!.collapse(firstVisibleLine.querySelector('.token')!.firstChild!, 0);
	await userEvent.keyboard('{ArrowUp}');
	expect(document.activeElement).toBe(collapseButton.element());
	await userEvent.keyboard('{ArrowUp}');
	expect(document.activeElement?.closest('.code-wrapper')).not.toBeNull();
	const anchorNode = window.getSelection()!.anchorNode;
	const anchorElement = anchorNode instanceof Element ? anchorNode : anchorNode?.parentElement;
	expect(anchorElement?.closest('.code-line')?.getAttribute('data-line')).toBe('1');

	collapseButton.element().focus();
	await userEvent.keyboard('{Enter}');
	await expect.element(page.getByText('hidden second line')).not.toBeInTheDocument();

	const lastVisibleLine = document.querySelector<HTMLElement>('[data-line="6"]')!;
	pre.focus();
	window.getSelection()!.collapse(lastVisibleLine.querySelector('.token')!.firstChild!, 0);
	await userEvent.keyboard('{ArrowUp}');
	const collapsedGapButton = document.querySelector<HTMLButtonElement>(
		'button[data-template-control="gap"]'
	)!;
	expect(document.activeElement).toBe(collapsedGapButton);
	await userEvent.keyboard('{Enter}');
	await expect.element(page.getByText('hidden second line')).toBeVisible();

	await userEvent.click(document.querySelector<HTMLButtonElement>('button.template-label')!);
	await expect.element(page.getByText('hidden second line')).not.toBeInTheDocument();
	await userEvent.click(
		document.querySelector<HTMLButtonElement>('button[data-template-control="gap"]')!
	);
	await expect.element(page.getByText('hidden second line')).toBeVisible();

	await view.rerender({
		lines,
		annotations: [],
		fileKey: 'second.py',
		collapseTemplateBlocks: true
	});
	await expect.element(page.getByText('hidden second line')).not.toBeInTheDocument();
	expect(
		document.querySelector<HTMLButtonElement>('button.template-label')?.dataset.templateKey
	).toBe('second.py:1:6');
});

test('read-only template blocks expose one control to tab navigation', async () => {
	await render(CodeBlock, {
		props: {
			lines,
			annotations: [],
			fileKey: 'readonly.py',
			annotatable: false,
			collapseTemplateBlocks: true
		}
	});

	const collapsedLabel = document.querySelector<HTMLButtonElement>('button.template-label')!;
	const gapButton = document.querySelector<HTMLButtonElement>(
		'button[data-template-control="gap"]'
	)!;
	expect(collapsedLabel.tabIndex).toBe(-1);
	expect(gapButton.tabIndex).toBe(0);

	gapButton.focus();
	await userEvent.keyboard('{Enter}');
	await expect.element(page.getByText('hidden second line')).toBeVisible();

	const expandedLabel = page.getByRole('button', { name: 'Collapse template block' });
	expect(expandedLabel.element().tabIndex).toBe(0);
	expect(document.querySelector('button[data-template-control="gap"]')).toBeNull();

	expandedLabel.element().focus();
	await userEvent.keyboard('{Enter}');
	await expect.element(page.getByText('hidden second line')).not.toBeInTheDocument();
	const restoredGap = document.querySelector<HTMLButtonElement>(
		'button[data-template-control="gap"]'
	)!;
	expect(restoredGap.tabIndex).toBe(0);
	expect(document.activeElement).toBe(restoredGap);
});
