<script lang="ts">
	import ArrowDownIcon from '@lucide/svelte/icons/arrow-down';
	import ArrowUpIcon from '@lucide/svelte/icons/arrow-up';
	import { cn } from '$lib/utils/tailwind';

	let {
		moveUpLabel,
		moveDownLabel,
		disableUp = false,
		disableDown = false,
		onmoveup,
		onmovedown,
		class: className
	}: {
		moveUpLabel: string;
		moveDownLabel: string;
		disableUp?: boolean;
		disableDown?: boolean;
		onmoveup: () => void;
		onmovedown: () => void;
		class?: string;
	} = $props();
</script>

<div class={cn('flex items-center gap-1', className)}>
	<button
		type="button"
		onclick={onmoveup}
		disabled={disableUp}
		aria-label={moveUpLabel}
		title={moveUpLabel}
		class="touch-target btn-icon preset-tonal btn-icon-sm disabled:pointer-events-none disabled:opacity-35"
	>
		<ArrowUpIcon class="size-4" aria-hidden="true" />
	</button>
	<button
		type="button"
		onclick={onmovedown}
		disabled={disableDown}
		aria-label={moveDownLabel}
		title={moveDownLabel}
		class="touch-target btn-icon preset-tonal btn-icon-sm disabled:pointer-events-none disabled:opacity-35"
	>
		<ArrowDownIcon class="size-4" aria-hidden="true" />
	</button>
</div>
