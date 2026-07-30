<script lang="ts">
	import { cn } from '$lib/utils/tailwind';

	let {
		colspan,
		class: className
	}: {
		colspan: number;
		/** Override the spacer height when the layout leaves a different gap above the table. */
		class?: string;
	} = $props();
</script>

<!--
	First row of a sticky thead: paints an opaque strip above the header row so
	scrolled content cannot peek through the gap the page layout leaves there.
-->
<tr aria-hidden="true">
	<th
		data-table-header-spacer
		{colspan}
		class={cn('h-3 border-0 bg-surface-50-950 p-0!', className)}
	></th>
</tr>
