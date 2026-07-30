import { expect, test } from 'vitest';
import { render } from 'vitest-browser-svelte';
import CodeBlock from './CodeBlock.svelte';
import CodeBlockSkeleton from './CodeBlockSkeleton.svelte';
import { GUTTER_WIDTH } from './codeblock-annotation-rects';
import type { LineData } from './highlight-model';

const lines: LineData = {
	paletteId: 'gutter-test',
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
	lines: ['def greet(name):', '    return name'].map((text, index) => ({
		line: index + 1,
		isTemplate: false,
		tokens: [{ text, style: 0 }]
	}))
};

function gutterOf(element: Element): number {
	const before = getComputedStyle(element, '::before');
	return parseFloat(before.width) + parseFloat(before.marginRight);
}

test('code content starts one gutter in, and the estimate constant matches', async () => {
	await render(CodeBlock, {
		props: { lines, annotations: [], fileKey: 'gutter.py' }
	});

	const line = document.querySelector<HTMLElement>('.code-line[data-line="1"]')!;
	expect(gutterOf(line)).toBeCloseTo(GUTTER_WIDTH, 1);

	// The invariant the estimate depends on: column arithmetic starts where the text does.
	const walker = document.createTreeWalker(line, NodeFilter.SHOW_TEXT);
	let text: Node | null = null;
	while (walker.nextNode()) {
		if (walker.currentNode.nodeValue?.trim()) {
			text = walker.currentNode;
			break;
		}
	}
	const range = document.createRange();
	range.selectNodeContents(text!);
	expect(range.getBoundingClientRect().left - line.getBoundingClientRect().left).toBeCloseTo(
		GUTTER_WIDTH,
		1
	);
});

test('the skeleton reserves the same gutter as a rendered code block', async () => {
	await render(CodeBlockSkeleton, { props: { lines: 3 } });

	const numberColumn = document.querySelector<HTMLElement>('.animate-pulse span')!;
	const style = getComputedStyle(numberColumn);
	expect(parseFloat(style.width) + parseFloat(style.marginRight)).toBeCloseTo(GUTTER_WIDTH, 1);
});
