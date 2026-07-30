import { describe, expect, it } from 'vitest';
import { MobileSwitcherState } from './mobile-switcher.svelte';

describe('MobileSwitcherState', () => {
	it('clamps scroll movement and settles according to its latest direction', () => {
		const state = new MobileSwitcherState();
		state.reset(0);

		expect(state.scroll(30, 500, 48, false)).toBe(true);
		expect(state.offset).toBe(30);
		state.settle(48);
		expect(state.offset).toBe(30);

		expect(state.scroll(80, 500, 48, false)).toBe(true);
		state.settle(48);
		expect(state.offset).toBe(48);

		expect(state.scroll(10, 500, 48, false)).toBe(true);
		state.settle(48);
		expect(state.offset).toBe(0);
		expect(state.scroll(20, 500, 48, true)).toBe(false);
	});
});
