<script lang="ts">
	import { onDestroy } from 'svelte';
	import { m } from '$lib/paraglide/messages';
	import {
		createResizableDivider,
		RESIZE_HANDLE_BAR
	} from '$lib/components/resizable-divider.svelte';
	import {
		DividerJunction,
		JUNCTION_RADIUS,
		type DividerJunction as DividerJunctionType
	} from '$lib/components/divider-junction.svelte';
	import { cn } from '$lib/utils/tailwind';

	let {
		label,
		min,
		max,
		value,
		controls,
		junction,
		junctionPanel,
		setFromClientX,
		persist,
		reset,
		onKey
	}: {
		label: string;
		min: number;
		max: number;
		value: number;
		controls: string;
		junction?: DividerJunctionType;
		junctionPanel: boolean;
		setFromClientX: (clientX: number) => void;
		persist: () => void;
		reset: () => void;
		onKey: (event: KeyboardEvent) => void;
	} = $props();

	const localJunction = new DividerJunction();
	const activeJunction = () => junction ?? localJunction;
	const divider = createResizableDivider({
		junction: activeJunction,
		setFromPointer: (event) => setFromClientX(event.clientX),
		nearJunction: (event) => {
			const rows = junctionPanel ? junction?.rows : null;
			return rows ? Math.abs(event.clientY - rows.junctionY()) <= JUNCTION_RADIUS : false;
		},
		partner: () => {
			const rows = junctionPanel ? junction?.rows : null;
			return rows
				? {
						setFromClient: rows.setFromClientY,
						persist: rows.persist,
						reset: rows.reset
					}
				: null;
		},
		partnerCoord: (event) => event.clientY,
		persist: () => persist(),
		reset: () => reset(),
		onKey: (event) => onKey(event)
	});

	onDestroy(divider.dispose);
</script>

<!-- svelte-ignore a11y_no_noninteractive_tabindex, a11y_no_noninteractive_element_interactions -->
<div
	role="separator"
	aria-orientation="vertical"
	aria-label={`${m.resizer_label()}: ${label}`}
	aria-valuemin={Math.round(min)}
	aria-valuemax={max}
	aria-valuenow={Math.round(value)}
	aria-controls={controls}
	tabindex="0"
	class={cn(
		'group relative z-40 -mx-2 hidden w-4 shrink-0 items-center justify-center focus:outline-none md:flex',
		(divider.hot || divider.dualDragging) && junctionPanel ? 'cursor-move' : 'cursor-col-resize'
	)}
	onpointerdown={divider.startPointer}
	onpointermove={divider.movePointer}
	onpointerup={divider.endPointer}
	onpointercancel={divider.endPointer}
	onlostpointercapture={divider.losePointerCapture}
	onpointerleave={divider.leavePointer}
	ondblclick={divider.onDblclick}
	onkeydown={divider.onKey}
>
	<div
		class={cn(
			RESIZE_HANDLE_BAR,
			(divider.hot || divider.dualDragging) && junctionPanel && 'w-0.5 bg-surface-400-600'
		)}
	></div>
</div>
