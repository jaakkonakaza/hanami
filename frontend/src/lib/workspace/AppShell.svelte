<script lang="ts">
	import type { Snippet } from 'svelte';
	import ScrollRegion from './ScrollRegion.svelte';

	let {
		chrome,
		children
	}: {
		/** Navbar and tab rows. Rendered as flex rows above the page. */
		chrome?: Snippet;
		children: Snippet;
	} = $props();
</script>

<!-- The shell owns the viewport: chrome is a flex row and the page scrolls inside a region, so
     nothing below needs to know how tall the chrome is. A workspace that fills the region with
     its own panels simply never overflows it, and those panels scroll instead.

     The region is the positioning context for that page area, so a workspace banner anchors to the
     top of the page with `absolute top-*` instead of restating the chrome's height. It stays put
     because a workspace never scrolls this region; an ordinary page that does scroll should use a
     sticky header rather than an absolute overlay. -->
<div class="flex h-dvh flex-col overflow-hidden">
	{@render chrome?.()}
	<ScrollRegion element="main" class="relative flex flex-col" data-hanami-shell>
		{@render children()}
	</ScrollRegion>
</div>
