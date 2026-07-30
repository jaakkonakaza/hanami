<script lang="ts">
	import type { Snippet } from 'svelte';
	import type { HTMLAnchorAttributes } from 'svelte/elements';
	import { cn, navbarCrumbControl } from '$lib/utils/tailwind';
	import NavbarSeparator from './NavbarSeparator.svelte';

	let {
		children,
		separator = true,
		class: className,
		...attributes
	}: HTMLAnchorAttributes & {
		children: Snippet;
		separator?: boolean;
	} = $props();
</script>

{#if separator}<NavbarSeparator />{/if}
<a {...attributes} class={cn(navbarCrumbControl, className)}>
	{@render children()}
</a>
