import type { ActionReturn } from 'svelte/action';
import { nearestScroller, scrollViewportRect } from './scroll';

export type ScrollSpyPosition = {
	id: string;
	top: number;
	bottom: number;
};

export type ScrollSpyViewport = {
	top: number;
	bottom: number;
};

export function scrollSpyNearestBoundary(
	items: ScrollSpyPosition[],
	boundary: number
): string | null {
	let nearest: { id: string; distance: number; containsBoundary: boolean } | null = null;

	for (const item of items) {
		const containsBoundary = item.top <= boundary && item.bottom > boundary;
		const distance = containsBoundary
			? 0
			: Math.min(Math.abs(item.top - boundary), Math.abs(item.bottom - boundary));
		if (
			!nearest ||
			(containsBoundary && !nearest.containsBoundary) ||
			(containsBoundary === nearest.containsBoundary && distance < nearest.distance)
		) {
			nearest = { id: item.id, distance, containsBoundary };
		}
	}

	return nearest?.id ?? null;
}

export function scrollSpyItemForViewport(
	items: ScrollSpyPosition[],
	atEnd: boolean,
	boundary: number
): string | null {
	if (items.length === 0) return null;
	if (atEnd) return items.at(-1)?.id ?? null;
	return scrollSpyNearestBoundary(items, boundary);
}

export function scrollSpyBoundaryForProgress(
	viewport: ScrollSpyViewport,
	scrollProgress: number
): number {
	const progress = Math.min(1, Math.max(0, scrollProgress));
	return viewport.top + (viewport.bottom - viewport.top) * progress;
}

export function scrollSpyProgressiveBoundary(
	viewport: ScrollSpyViewport,
	scrollTop: number,
	scrollHeight: number,
	clientHeight: number
): number {
	const maximumScroll = Math.max(0, scrollHeight - clientHeight);
	return scrollSpyBoundaryForProgress(
		viewport,
		maximumScroll === 0 ? 0 : scrollTop / maximumScroll
	);
}

type ScrollSpyOptions = {
	lockedId: string | null;
	onactive: (id: string) => void;
	onsettled: () => void;
};

type ScrollSpyConfiguration<Options extends ScrollSpyOptions> = {
	itemIds: (options: Options) => readonly string[];
	itemElement: (node: HTMLElement, id: string) => HTMLElement | null;
};

export function createScrollSpy<Options extends ScrollSpyOptions>(
	configuration: ScrollSpyConfiguration<Options>
): (node: HTMLElement, options: Options) => ActionReturn<Options> {
	return (node, options) => {
		let current = options;
		let frame = 0;
		let settleTimeout: ReturnType<typeof setTimeout> | undefined;
		let settledId: string | null = null;

		function measure() {
			frame = 0;
			if (current.lockedId) return;

			const items = configuration.itemIds(current).flatMap((id) => {
				const element = configuration.itemElement(node, id);
				if (!element) return [];
				const rect = element.getBoundingClientRect();
				return [{ id, top: rect.top, bottom: rect.bottom }];
			});
			const viewport = scrollViewportRect(node);
			if (settledId) {
				const settled = items.find((item) => item.id === settledId);
				if (settled && settled.bottom > viewport.top && settled.top < viewport.bottom) return;
				settledId = null;
			}

			const scroller = nearestScroller(node);
			const atEnd =
				scroller !== null &&
				scroller.scrollHeight > scroller.clientHeight + 2 &&
				scroller.scrollTop + scroller.clientHeight >= scroller.scrollHeight - 2;
			const boundary = scrollSpyProgressiveBoundary(
				viewport,
				scroller?.scrollTop ?? 0,
				scroller?.scrollHeight ?? viewport.bottom - viewport.top,
				scroller?.clientHeight ?? viewport.bottom - viewport.top
			);
			const activeId = scrollSpyItemForViewport(items, atEnd, boundary);
			if (activeId) current.onactive(activeId);
		}

		function schedule() {
			if (!frame) frame = requestAnimationFrame(measure);
		}

		function handleScroll() {
			if (current.lockedId) {
				clearTimeout(settleTimeout);
				settleTimeout = setTimeout(() => {
					settledId = current.lockedId;
					current.onsettled();
					schedule();
				}, 150);
			} else {
				settledId = null;
				measure();
			}
		}

		// Scroll events do not bubble, so nested page regions are observed in the capture phase.
		window.addEventListener('scroll', handleScroll, { passive: true, capture: true });
		window.addEventListener('resize', schedule, { passive: true });
		const resizeObserver = new ResizeObserver(schedule);
		resizeObserver.observe(node);
		schedule();

		return {
			update(next) {
				if (next.lockedId && next.lockedId !== current.lockedId) settledId = null;
				current = next;
				if (current.lockedId) handleScroll();
				else schedule();
			},
			destroy() {
				window.removeEventListener('scroll', handleScroll, { capture: true });
				window.removeEventListener('resize', schedule);
				resizeObserver.disconnect();
				cancelAnimationFrame(frame);
				clearTimeout(settleTimeout);
			}
		};
	};
}
