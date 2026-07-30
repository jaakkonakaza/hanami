import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { newAnnotation } from '$lib/annotations/annotations';
import CodeBlock from './CodeBlock.svelte';
import { serverCodeLayout } from './codeblock-ssr-layout';
import type { LineData } from './highlight-model';

const lines: LineData = {
	paletteId: 'line-pitch-test',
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
		'def probe(seed):',
		'    checkpoint = seed + 8',
		'    ledger = [checkpoint]',
		'    total = 0',
		'    return total'
	].map((text, index) => ({ line: index + 1, isTemplate: false, tokens: [{ text, style: 0 }] }))
};

/** Rows of a multi-line highlight, tallest-first so the corner fillets are excluded. */
function highlightRows(): DOMRect[] {
	const group = document.querySelector('.annotation-group');
	if (!group) return [];
	return [...group.children]
		.map((child) => child.getBoundingClientRect())
		.filter((rect) => rect.height > 10)
		.sort((a, b) => a.top - b.top);
}

function pitch(): number {
	const line = document.querySelector('.code-line')!;
	return parseFloat(getComputedStyle(line).lineHeight);
}

test('highlight rows tile the line pitch with no overlap and no gap', async () => {
	await render(CodeBlock, {
		props: {
			lines,
			annotations: [
				newAnnotation(
					{ startLine: 2, startColumn: 1, endLine: 5, endColumn: 3 },
					{ id: 'SpanNote0001' }
				)
			],
			fileKey: 'pitch.py'
		}
	});

	await vi.waitFor(() => expect(highlightRows().length).toBeGreaterThan(2), { timeout: 5_000 });

	const rows = highlightRows();
	const step = pitch();
	for (const row of rows) expect(row.height).toBeCloseTo(step, 2);
	// The seam this guards: a row taller than the pitch double-darkens where it laps the next.
	for (let i = 1; i < rows.length; i += 1) {
		expect(rows[i].top - rows[i - 1].top).toBeCloseTo(step, 2);
		expect(rows[i - 1].bottom - rows[i].top).toBeCloseTo(0, 2);
	}
});

test('native selection rows tile the line pitch', async () => {
	await render(CodeBlock, { props: { lines, annotations: [], fileKey: 'pitch.py' } });

	const all = [...document.querySelectorAll('.code-line')];
	const range = document.createRange();
	range.setStart(all[1], 0);
	range.setEnd(all[4], all[4].childNodes.length);

	const rows: DOMRect[] = [];
	for (const rect of [...range.getClientRects()]
		.filter((rect) => rect.width > 2)
		.sort((a, b) => a.top - b.top)) {
		if (!rows.length || rect.top - rows[rows.length - 1].top > 3) rows.push(rect);
	}

	// The browser paints selection over the font's content area, so the pitch must be at least that
	// tall or every selected row laps the next one.
	const step = pitch();
	expect(rows.length).toBeGreaterThan(2);
	for (const row of rows) expect(row.height).toBeLessThanOrEqual(step + 0.01);
	for (let i = 1; i < rows.length; i += 1) {
		expect(rows[i - 1].bottom - rows[i].top).toBeLessThanOrEqual(0.01);
	}
});

test('a long line scrolls instead of wrapping, so a line stays one row', async () => {
	const longLine: LineData = {
		...lines,
		lines: [{ line: 1, isTemplate: false, tokens: [{ text: 'x'.repeat(400), style: 0 }] }]
	};
	await render(CodeBlock, { props: { lines: longLine, annotations: [], fileKey: 'wrap.py' } });

	const wrapper = document.querySelector<HTMLElement>('.code-wrapper')!;
	// Row indexing maps a line number to a row, so a wrapped line would silently misplace every
	// annotation below it. Overflowing horizontally is what keeps that mapping one to one.
	expect(getComputedStyle(document.querySelector('.code-block')!).whiteSpace).toBe('pre');
	expect(wrapper.scrollWidth).toBeGreaterThan(wrapper.clientWidth);
	expect(document.querySelector('.code-line')!.getBoundingClientRect().height).toBeLessThan(
		pitch() * 2
	);
});

test('horizontal shadows indicate code beyond both visible edges', async () => {
	const longLine: LineData = {
		...lines,
		lines: [{ line: 1, isTemplate: false, tokens: [{ text: 'x'.repeat(400), style: 0 }] }]
	};
	await render(CodeBlock, { props: { lines: longLine, annotations: [], fileKey: 'shadows.py' } });

	const wrapper = document.querySelector<HTMLElement>('.code-wrapper')!;
	const annotationOverlay = document.querySelector<HTMLElement>('.annotation-overlay')!;
	await vi.waitFor(() =>
		expect(document.querySelector('.code-scroll-shadow-right')).not.toBeNull()
	);
	expect(document.querySelector('.code-scroll-shadow-left')).toBeNull();
	const initialRightShadow = document.querySelector<HTMLElement>('.code-scroll-shadow-right')!;
	expect(getComputedStyle(initialRightShadow).backgroundImage).not.toBe('none');
	expect(document.querySelector('.code-scroll-shadow-cover')).toBeNull();

	wrapper.scrollLeft = wrapper.scrollWidth / 2;
	wrapper.dispatchEvent(new Event('scroll'));
	await vi.waitFor(() => expect(document.querySelector('.code-scroll-shadow-left')).not.toBeNull());
	const leftShadow = document.querySelector<HTMLElement>('.code-scroll-shadow-left')!;
	const rightShadow = document.querySelector<HTMLElement>('.code-scroll-shadow-right')!;
	expect(getComputedStyle(leftShadow).backgroundImage).not.toBe('none');
	expect(getComputedStyle(rightShadow).backgroundImage).not.toBe('none');
	expect(Number(getComputedStyle(annotationOverlay).zIndex)).toBeGreaterThan(
		Number(getComputedStyle(leftShadow).zIndex)
	);
	const wrapperRect = wrapper.getBoundingClientRect();
	const firstLine = document.querySelector<HTMLElement>('.code-line')!;
	const gutter = getComputedStyle(firstLine, '::before');
	const gutterWidth = Number.parseFloat(gutter.width) + Number.parseFloat(gutter.marginRight);
	expect(gutter.boxShadow).not.toBe('none');
	expect(leftShadow.getBoundingClientRect().left).toBeCloseTo(wrapperRect.left + gutterWidth, 1);
	expect(rightShadow.getBoundingClientRect().right).toBeCloseTo(wrapperRect.right, 1);

	wrapper.scrollLeft = wrapper.scrollWidth;
	wrapper.dispatchEvent(new Event('scroll'));
	await vi.waitFor(() => expect(document.querySelector('.code-scroll-shadow-right')).toBeNull());
	expect(document.querySelector('.code-scroll-shadow-left')).not.toBeNull();
});

test('the server estimate places rows where the browser paints them', async () => {
	await render(CodeBlock, { props: { lines, annotations: [], fileKey: 'pitch.py' } });

	// The same origin the measured path uses, so the two placements are directly comparable.
	const origin = document.querySelector<HTMLElement>('.code-wrapper')!.getBoundingClientRect().top;
	const measured = [...document.querySelectorAll<HTMLElement>('.code-line')].map(
		(line) => line.getBoundingClientRect().top - origin
	);
	const estimated = serverCodeLayout(measured.length, []).lineRects;

	expect(estimated.map((rect) => Number(rect!.top.toFixed(2)))).toEqual(
		measured.map((top) => Number(top.toFixed(2)))
	);
	// Estimated rows tile, so a server-rendered highlight shows no seam before the first measurement.
	for (let i = 1; i < estimated.length; i += 1) {
		expect(estimated[i - 1]!.bottom).toBeCloseTo(estimated[i]!.top, 2);
	}
});
