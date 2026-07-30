import { describe, expect, test } from 'vitest';
import { categoryForViewport, categoryNearestBoundary } from './rubric-scroll-spy';

describe('categoryNearestBoundary', () => {
	const categories = [
		{ id: 'first', top: 100, bottom: 300 },
		{ id: 'second', top: 316, bottom: 516 },
		{ id: 'third', top: 532, bottom: 732 }
	];

	test.each([
		[0, 'first'],
		[200, 'first'],
		[308, 'first'],
		[309, 'second'],
		[400, 'second'],
		[900, 'third']
	])('selects the category nearest boundary %s', (boundary, expected) => {
		expect(categoryNearestBoundary(categories, boundary)).toBe(expected);
	});

	test('returns null when no categories are visible', () => {
		expect(categoryNearestBoundary([], 200)).toBeNull();
	});
});

describe('categoryForViewport', () => {
	const categories = [
		{ id: 'functionality', top: -400, bottom: 100 },
		{ id: 'code-structure', top: 116, bottom: 500 },
		{ id: 'code-clarity', top: 516, bottom: 620 }
	];
	const viewport = { top: 0, bottom: 600 };

	test('selects the first category at the start of the scroll region', () => {
		expect(categoryForViewport(categories, viewport, false, 0)).toBe('functionality');
	});

	test('moves the activation line down the viewport to reach a middle category', () => {
		expect(categoryForViewport(categories, viewport, false, 0.6)).toBe('code-structure');
	});

	test('selects the final category at the end of the scroll region', () => {
		expect(categoryForViewport(categories, viewport, true, 1)).toBe('code-clarity');
	});
});
