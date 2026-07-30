<script lang="ts">
	import CheckIcon from '@lucide/svelte/icons/check';
	import CircleIcon from '@lucide/svelte/icons/circle';
	import { cn } from '$lib/utils/tailwind';

	let { done, size = 'size-4' }: { done: boolean; size?: string } = $props();
</script>

{#if done}
	<CheckIcon
		class={cn('shrink-0 text-success-800 dark:text-success-300', size)}
		aria-hidden="true"
	/>
{:else}
	<CircleIcon class={cn('shrink-0 text-surface-400', size)} aria-hidden="true" />
{/if}
