import { describe, expect, it } from 'vitest';
import { bracketingAnchors, interpolatedScrollTarget } from './rail-scroll';

describe('bracketingAnchors', () => {
	it('returns the pair surrounding the position', () => {
		const anchors = [100, 200, 300, 400, 500].map((viewportY, index) => ({
			id: String(index),
			viewportY
		}));

		expect(bracketingAnchors(anchors, 350).map((anchor) => anchor.viewportY)).toEqual([300, 400]);
		expect(bracketingAnchors(anchors, 300).map((anchor) => anchor.viewportY)).toEqual([200, 300]);
	});

	it('uses one boundary anchor outside the available range', () => {
		const anchors = [100, 200, 300].map((viewportY, index) => ({ id: String(index), viewportY }));

		expect(bracketingAnchors(anchors, 50).map((anchor) => anchor.viewportY)).toEqual([100]);
		expect(bracketingAnchors(anchors, 350).map((anchor) => anchor.viewportY)).toEqual([300]);
		expect(bracketingAnchors([], 50)).toEqual([]);
	});
});

describe('interpolatedScrollTarget', () => {
	it('moves continuously between adjacent annotation alignments', () => {
		const alignments = [
			{ source: 100, target: 20 },
			{ source: 300, target: 180 }
		];

		expect(interpolatedScrollTarget(alignments, 100)).toBe(20);
		expect(interpolatedScrollTarget(alignments, 200)).toBe(100);
		expect(interpolatedScrollTarget(alignments, 300)).toBe(180);
	});

	it('holds the first and last alignment outside the annotated range', () => {
		const alignments = [
			{ source: 100, target: 20 },
			{ source: 300, target: 180 }
		];

		expect(interpolatedScrollTarget(alignments, 0)).toBe(20);
		expect(interpolatedScrollTarget(alignments, 400)).toBe(180);
	});

	it('takes the later alignment when two anchors share a position', () => {
		const alignments = [
			{ source: 100, target: 20 },
			{ source: 100, target: 60 }
		];

		expect(interpolatedScrollTarget(alignments, 100)).toBe(20);
		expect(interpolatedScrollTarget(alignments, 150)).toBe(60);
	});
});
