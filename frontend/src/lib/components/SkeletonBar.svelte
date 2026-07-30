<script lang="ts">
	import { cn } from '$lib/utils/tailwind';
	import type { HTMLAttributes } from 'svelte/elements';

	let {
		as = 'div',
		tone = 'surface',
		class: className,
		...rest
	}: {
		as?: string;
		tone?: 'surface' | 'primary';
		class?: string;
	} & HTMLAttributes<HTMLElement> = $props();
</script>

<svelte:element
	this={as}
	data-hanami-pending
	class={cn(
		'skeleton-bar',
		tone === 'primary'
			? 'bg-primary-200 dark:bg-primary-950'
			: 'bg-surface-200 dark:bg-surface-900',
		className
	)}
	{...rest}
></svelte:element>

<style>
	.skeleton-bar {
		animation: skeleton-bar-enter 180ms ease-out both;
	}

	.skeleton-bar.animate-pulse {
		animation:
			skeleton-bar-enter 180ms ease-out both,
			pulse 2s cubic-bezier(0.4, 0, 0.6, 1) 180ms infinite;
	}

	@keyframes skeleton-bar-enter {
		from {
			opacity: 0;
		}
	}

	@media (prefers-reduced-motion: reduce) {
		.skeleton-bar,
		.skeleton-bar.animate-pulse {
			animation: none;
		}
	}
</style>
