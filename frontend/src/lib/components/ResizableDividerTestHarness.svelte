<script lang="ts">
	import { onDestroy } from 'svelte';
	import { DividerJunction } from './divider-junction.svelte';
	import { createResizableDivider } from './resizable-divider.svelte';

	let { onPersist }: { onPersist?: () => void } = $props();
	const junction = new DividerJunction();
	const divider = createResizableDivider({
		junction: () => junction,
		setFromPointer: () => {},
		nearJunction: () => false,
		partner: () => null,
		partnerCoord: (event) => event.clientY,
		persist: () => onPersist?.(),
		reset: () => {},
		onKey: () => {}
	});
	onDestroy(divider.dispose);
</script>

<!-- svelte-ignore a11y_no_noninteractive_tabindex -->
<div
	role="separator"
	tabindex="0"
	onpointerdown={divider.startPointer}
	onpointermove={divider.movePointer}
	onpointerup={divider.endPointer}
	onpointercancel={divider.endPointer}
	onlostpointercapture={divider.losePointerCapture}
	onpointerleave={divider.leavePointer}
></div>
