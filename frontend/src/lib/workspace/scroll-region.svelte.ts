import { getContext, setContext } from 'svelte';

const SCROLL_REGION = Symbol('scroll-region');

/** The nearest scrolling element above a component. Null until the region mounts. */
export class ScrollRegionState {
	node = $state<HTMLElement | null>(null);
}

export function provideScrollRegion(): ScrollRegionState {
	const state = new ScrollRegionState();
	setContext(SCROLL_REGION, state);
	return state;
}

export function getScrollRegion(): ScrollRegionState | null {
	return getContext<ScrollRegionState | undefined>(SCROLL_REGION) ?? null;
}
