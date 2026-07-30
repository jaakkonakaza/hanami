/** Uses instant scrolling when the user prefers reduced motion. */
export function scrollBehavior(): ScrollBehavior {
	return window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth';
}

type ScrollOptions = {
	/** Gap left above the target, for a sticky header that would otherwise cover it. */
	offset?: number;
	/** Skip the scroll when the target already sits fully in view. */
	onlyIfOffscreen?: boolean;
};

/** Resolved from the element, never captured at init: which ancestor scrolls can change with the
 *  breakpoint when a nested region stops scrolling below it. */
export function nearestScroller(element: HTMLElement): HTMLElement | null {
	let parent = element.parentElement;
	while (parent) {
		const overflowY = getComputedStyle(parent).overflowY;
		if (overflowY === 'auto' || overflowY === 'scroll') return parent;
		parent = parent.parentElement;
	}
	return null;
}

/**
 * The visible box an element scrolls inside: its own scrolling ancestor, or the viewport when it has
 * none. Reading `window.innerHeight` instead is wrong in a workspace, where a panel scrolls and does
 * not start at the top of the screen.
 */
export function scrollViewportRect(element: HTMLElement): { top: number; bottom: number } {
	const container = nearestScroller(element);
	if (!container) return { top: 0, bottom: window.innerHeight };
	const rect = container.getBoundingClientRect();
	return { top: rect.top, bottom: rect.bottom };
}

function scrollWithin(
	container: HTMLElement,
	element: HTMLElement,
	{ offset = 0, onlyIfOffscreen = false }: ScrollOptions
): void {
	const elementRect = element.getBoundingClientRect();
	const containerRect = container.getBoundingClientRect();
	const topLimit = containerRect.top + offset;
	if (
		onlyIfOffscreen &&
		elementRect.top >= topLimit &&
		elementRect.bottom <= containerRect.bottom
	) {
		return;
	}
	container.scrollBy({ top: elementRect.top - topLimit, behavior: scrollBehavior() });
}

/**
 * Scrolls the target's own scrolling ancestor so it sits `offset` below that container's top edge.
 * Resolving from the target rather than from the caller is what makes this correct inside a
 * workspace, where the panel a target lives in scrolls rather than the page.
 */
export function scrollToElement(target: string | HTMLElement, options: ScrollOptions = {}): void {
	const element = typeof target === 'string' ? document.getElementById(target) : target;
	if (!element) return;
	const container = nearestScroller(element);
	if (container) scrollWithin(container, element, options);
}
