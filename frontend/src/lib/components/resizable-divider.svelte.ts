/** Pointer and keyboard behavior shared by horizontal and vertical pane dividers. */
import type { DividerJunction } from './divider-junction.svelte';

export const RESIZE_HANDLE_BAR =
	'h-full w-px bg-surface-300-700 transition-[width,background-color] group-hover:w-0.5 group-hover:bg-surface-400-600 group-focus-visible:ring-2 group-focus-visible:ring-focus-ring group-focus-visible:outline-none';

/** The cross-axis divider a drag near the junction moves in tandem. */
type Partner = {
	setFromClient: (coord: number) => void;
	persist: () => void;
	reset: () => void;
};

type DividerConfig = {
	junction: () => DividerJunction;
	setFromPointer: (event: PointerEvent) => void;
	nearJunction: (event: { clientX: number; clientY: number }) => boolean;
	partner: () => Partner | null;
	/** Pointer coordinate along the partner divider's axis. */
	partnerCoord: (event: PointerEvent) => number;
	persist: () => void;
	reset: () => void;
	onKey: (event: KeyboardEvent) => void;
};

export function createResizableDivider(config: DividerConfig) {
	let isDragging = $state(false);
	let dualDragging = $state(false);
	let active: { pointerId: number; target: HTMLElement } | null = null;

	function startPointer(event: PointerEvent) {
		event.preventDefault();
		const target = event.currentTarget as HTMLElement;
		target.setPointerCapture(event.pointerId);
		active = { pointerId: event.pointerId, target };
		isDragging = true;
		dualDragging = config.nearJunction(event);
		config.setFromPointer(event);
		if (dualDragging) config.partner()?.setFromClient(config.partnerCoord(event));
		document.body.classList.add('select-none');
	}

	function movePointer(event: PointerEvent) {
		if (!isDragging) {
			config.junction().hot = config.nearJunction(event);
			return;
		}
		if (active?.pointerId !== event.pointerId) return;
		config.setFromPointer(event);
		if (dualDragging) config.partner()?.setFromClient(config.partnerCoord(event));
	}

	function finishPointer(event?: PointerEvent, releaseCapture = true) {
		const current = active;
		if (!isDragging || !current) return;
		isDragging = false;
		active = null;
		if (releaseCapture && current.target.hasPointerCapture(current.pointerId)) {
			current.target.releasePointerCapture(current.pointerId);
		}
		document.body.classList.remove('select-none');
		const near = event ? config.nearJunction(event) : false;
		config.persist();
		if (dualDragging) config.partner()?.persist();
		dualDragging = false;
		config.junction().hot = near;
	}

	function endPointer(event: PointerEvent) {
		if (active?.pointerId !== event.pointerId) return;
		finishPointer(event);
	}

	function losePointerCapture(event: PointerEvent) {
		if (active?.pointerId !== event.pointerId) return;
		finishPointer(undefined, false);
	}

	function dispose() {
		finishPointer();
		config.junction().hot = false;
	}

	function leavePointer() {
		if (!isDragging) config.junction().hot = false;
	}

	function onDblclick(event: MouseEvent) {
		config.reset();
		if (config.nearJunction(event)) config.partner()?.reset();
	}

	return {
		startPointer,
		movePointer,
		endPointer,
		losePointerCapture,
		dispose,
		leavePointer,
		onDblclick,
		onKey: config.onKey,
		/** Both dividers are active while the junction is hot. */
		get hot() {
			return config.junction().hot;
		},
		get dualDragging() {
			return dualDragging;
		}
	};
}
