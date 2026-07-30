import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import CodeBlock from './CodeBlock.svelte';
import type { LineData } from './highlight-model';

const lineData = (lineCount: number): LineData => ({
	paletteId: 'batch-render-test',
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
	lines: Array.from({ length: lineCount }, (_, index) => ({
		line: index + 1,
		isTemplate: false,
		tokens: [{ text: `line ${index + 1}`, style: 0 }]
	}))
});

test('reports render completion only after the last batch is in the DOM', async () => {
	const domLineCounts: number[] = [];
	const onRenderComplete = vi.fn(() => {
		domLineCounts.push(document.querySelectorAll('.code-line').length);
	});

	await render(CodeBlock, {
		props: {
			lines: lineData(7),
			annotations: [],
			fileKey: 'batch.py',
			renderBatchSize: 3,
			onRenderComplete
		}
	});

	await vi.waitFor(() => expect(onRenderComplete).toHaveBeenCalled());
	expect(domLineCounts).toEqual([7]);
});

test('reports completion against the full DOM when batching is disabled', async () => {
	const domLineCounts: number[] = [];
	const onRenderComplete = vi.fn(() => {
		domLineCounts.push(document.querySelectorAll('.code-line').length);
	});

	await render(CodeBlock, {
		props: {
			lines: lineData(4),
			annotations: [],
			fileKey: 'batch.py',
			onRenderComplete
		}
	});

	await vi.waitFor(() => expect(onRenderComplete).toHaveBeenCalled());
	expect(domLineCounts).toEqual([4]);
});

test('keeps large sticky gutters off Chromium filtered compositing layers', async () => {
	const onRenderComplete = vi.fn();

	await render(CodeBlock, {
		props: {
			lines: lineData(300),
			annotations: [],
			fileKey: 'large.py',
			renderBatchSize: 8,
			onRenderComplete
		}
	});

	await vi.waitFor(() => expect(onRenderComplete).toHaveBeenCalled());
	const firstLine = document.querySelector<HTMLElement>('.code-line')!;
	expect(getComputedStyle(firstLine, '::before').backdropFilter).toBe('none');
});
