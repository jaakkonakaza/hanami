import { afterEach, expect, test, vi } from 'vitest';
import { scrollBehavior } from './scroll';

afterEach(() => {
	vi.unstubAllGlobals();
});

test.each([
	{ reduced: true, expected: 'auto' },
	{ reduced: false, expected: 'smooth' }
])('uses $expected scrolling when reduced motion is $reduced', ({ reduced, expected }) => {
	vi.stubGlobal('window', { matchMedia: () => ({ matches: reduced }) });

	expect(scrollBehavior()).toBe(expected);
});
