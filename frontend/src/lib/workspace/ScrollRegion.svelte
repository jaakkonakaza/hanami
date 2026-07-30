<script lang="ts">
	import type { Snippet } from 'svelte';
	import { cn } from '$lib/utils/tailwind';
	import { provideScrollRegion } from './scroll-region.svelte';

	let {
		element = 'div',
		class: className,
		children,
		...rest
	}: {
		/** Semantic root. The application shell uses `main`; nested panel regions remain `div`s. */
		element?: 'div' | 'main';
		/** Padding and layout for the scrolling content. Overflow is owned by this component. */
		class?: string;
		children: Snippet;
		[attribute: string]: unknown;
	} = $props();

	const region = provideScrollRegion();

	function register(node: HTMLElement) {
		region.node = node;
		return () => {
			if (region.node === node) region.node = null;
		};
	}
</script>

<svelte:element
	this={element}
	{...rest}
	{@attach register}
	data-scroll-region
	class={cn('min-h-0 flex-1 overflow-y-auto overscroll-contain', className)}
>
	{@render children()}
</svelte:element>
