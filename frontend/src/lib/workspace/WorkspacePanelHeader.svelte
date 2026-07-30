<script lang="ts">
	import type { Snippet } from 'svelte';
	import { cn } from '$lib/utils/tailwind';

	let {
		title,
		actions,
		class: className
	}: {
		title: string;
		actions?: Snippet;
		class?: string;
	} = $props();
</script>

<header class={cn('flex min-h-10 items-center justify-between gap-3', className)}>
	<h2 class="text-lg font-semibold text-surface-950-50">{title}</h2>
	{@render actions?.()}
</header>
