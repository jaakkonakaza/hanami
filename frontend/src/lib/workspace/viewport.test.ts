import { describe, expect, it } from 'vitest';
import { viewportHint } from './viewport.svelte';

describe('viewportHint', () => {
	it.each([
		['narrow', 'narrow'],
		['medium', 'medium'],
		['wide', 'wide'],
		[undefined, 'wide'],
		['invalid', 'wide']
	] as const)('normalizes %s to %s', (value, expected) => {
		expect(viewportHint(value)).toBe(expected);
	});
});
