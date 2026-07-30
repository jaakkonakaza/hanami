import { describe, expect, it } from 'vitest';
import {
	cornerStyles,
	estimateAnnotationSpans,
	type AnnotationSpan
} from './codeblock-annotation-rects';

const span = (left: number, right: number, top = 0): AnnotationSpan => ({
	left,
	right,
	top,
	height: 17
});

describe('cornerStyles', () => {
	it('rounds every corner of a lone piece', () => {
		const [only] = cornerStyles([span(10, 90)], 2);
		expect(only.start).toEqual({ top: 'extern', bottom: 'extern' });
		expect(only.end).toEqual({ top: 'extern', bottom: 'extern' });
	});

	it('flattens edges that line up with the neighbour', () => {
		const [first, second] = cornerStyles([span(10, 90), span(10, 90, 17)], 2);
		expect(first.start.bottom).toBe('flat');
		expect(first.end.bottom).toBe('flat');
		expect(second.start.top).toBe('flat');
		expect(second.end.top).toBe('flat');
	});

	it('marks a concave corner where the next piece extends further right', () => {
		const [first, second] = cornerStyles([span(10, 50), span(10, 90, 17)], 2);
		expect(first.end.bottom).toBe('intern');
		expect(second.end.top).toBe('extern');
	});

	it('marks a concave corner where the piece starts right of the one above', () => {
		const [, second] = cornerStyles([span(0, 90), span(30, 90, 17)], 2);
		expect(second.start.top).toBe('intern');
	});

	it('only marks a left fillet when the piece below actually spans that edge', () => {
		const contained = cornerStyles([span(30, 90), span(0, 90, 17)], 2);
		expect(contained[0].start.bottom).toBe('intern');

		const disjoint = cornerStyles([span(30, 90), span(0, 20, 17)], 2);
		expect(disjoint[0].start.bottom).toBe('extern');
	});

	it('treats sub-epsilon differences as aligned', () => {
		const [first] = cornerStyles([span(10, 90), span(11, 91, 17)], 4);
		expect(first.start.bottom).toBe('flat');
		expect(first.end.bottom).toBe('flat');
	});

	it('classifies a staircase across three pieces', () => {
		const pieces = cornerStyles([span(40, 90), span(0, 90, 17), span(0, 30, 34)], 2);
		expect(pieces[0].start.bottom).toBe('intern');
		// The middle piece juts further left than the one above, so its top-left is a convex corner.
		expect(pieces[1].start.top).toBe('extern');
		expect(pieces[1].end.top).toBe('flat');
		expect(pieces[1].end.bottom).toBe('extern');
		expect(pieces[2].end.top).toBe('intern');
	});
});

describe('estimateAnnotationSpans', () => {
	it('keeps an empty row in a multiline annotation', () => {
		const spans = estimateAnnotationSpans(
			[
				{ top: 0, height: 17 },
				{ top: 17, height: 17 },
				{ top: 34, height: 17 }
			],
			[12, 0, 12],
			{ id: 'note', startLine: 1, startColumn: 2, endLine: 3, endColumn: 8 }
		);

		expect(spans).toHaveLength(3);
		expect(spans[1]).toMatchObject({ top: 17, height: 17 });
		expect(spans[1].right).toBeGreaterThan(spans[0].left);
	});
});
