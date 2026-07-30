import { getContext, setContext } from 'svelte';
import { MediaQuery } from 'svelte/reactivity';

/** Matches the `lg` and `md` breakpoints the layout classes use. */
const WIDE_QUERY = '(min-width: 1024px)';
const MEDIUM_QUERY = '(min-width: 768px)';

export type ViewportHint = 'narrow' | 'medium' | 'wide';

export const VIEWPORT_COOKIE = 'hanami-viewport';

export function viewportHint(value: string | undefined): ViewportHint {
	return value === 'narrow' || value === 'medium' ? value : 'wide';
}

const VIEWPORT = Symbol('viewport');

/**
 * The one place a viewport media query may be constructed. The hint comes from a cookie the client
 * writes before its first navigation, so the server renders the structure the browser will keep; the
 * media queries then track live resizes without a reload.
 */
export class ViewportState {
	readonly #wide: MediaQuery;
	readonly #medium: MediaQuery;

	constructor(hint: ViewportHint) {
		this.#wide = new MediaQuery(WIDE_QUERY, hint === 'wide');
		this.#medium = new MediaQuery(MEDIUM_QUERY, hint !== 'narrow');
	}

	get wide(): boolean {
		return this.#wide.current;
	}

	get medium(): boolean {
		return this.#medium.current;
	}
}

export function provideViewport(hint: ViewportHint): ViewportState {
	const state = new ViewportState(hint);
	setContext(VIEWPORT, state);
	return state;
}

/**
 * Falls back to a wide viewport so a component can be rendered in isolation, in a test or a story,
 * without staging the whole app shell. The real shell always provides one, which
 * `architecture.test.ts` asserts, so the fallback never decides layout for a user.
 */
export function getViewport(): ViewportState {
	return (
		getContext<ViewportState | undefined>(VIEWPORT) ?? (isolated ??= new ViewportState('wide'))
	);
}

let isolated: ViewportState | undefined;
