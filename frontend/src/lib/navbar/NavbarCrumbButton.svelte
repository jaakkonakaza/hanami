<script lang="ts">
	import type { Snippet } from 'svelte';
	import type { HTMLButtonAttributes } from 'svelte/elements';
	import NavbarSeparator from './NavbarSeparator.svelte';
	import { cn, navbarCrumbControl } from '$lib/utils/tailwind';

	let {
		children,
		separator = true,
		type = 'button',
		class: className,
		...attributes
	}: HTMLButtonAttributes & {
		children: Snippet;
		separator?: boolean;
	} = $props();
</script>

{#if separator}<NavbarSeparator />{/if}
<button {...attributes} {type} class={cn(navbarCrumbControl, className)}>
	{@render children()}
</button>
