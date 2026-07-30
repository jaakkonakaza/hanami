import { scrollViewportRect } from '$lib/utils/scroll';

type RevealNearViewportOptions = {
	distance?: number;
	immediate?: boolean;
};

/**
 * Runs `reveal` once an element approaches the visible viewport. File cards use this to keep their
 * complete document structure available without mounting every large code view during hydration.
 */
export function revealNearViewport(
	node: HTMLElement,
	reveal: () => void,
	{ distance = 600, immediate = false }: RevealNearViewportOptions = {}
): (() => void) | void {
	if (immediate || typeof IntersectionObserver === 'undefined') {
		const frame = requestAnimationFrame(reveal);
		return () => cancelAnimationFrame(frame);
	}
	let frame = 0;
	const observer = new IntersectionObserver(
		(entries) => {
			if (!entries.some((entry) => entry.isIntersecting)) return;
			cancelAnimationFrame(frame);
			frame = requestAnimationFrame(() => {
				frame = 0;
				const rect = node.getBoundingClientRect();
				const viewport = scrollViewportRect(node);
				if (rect.bottom < viewport.top - distance || rect.top > viewport.bottom + distance) return;
				reveal();
				observer.disconnect();
			});
		},
		{ rootMargin: `${distance}px 0px` }
	);
	observer.observe(node);
	return () => {
		cancelAnimationFrame(frame);
		observer.disconnect();
	};
}
