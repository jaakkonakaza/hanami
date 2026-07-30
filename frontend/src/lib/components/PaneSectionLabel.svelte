<script lang="ts">
	import { cn } from '$lib/utils/tailwind';
	import type { Snippet } from 'svelte';

	let { class: className, children }: { class?: string; children: Snippet } = $props();
</script>

<p class={cn('text-xs font-medium text-surface-500 dark:text-surface-400', className)}>
	{@render children()}
</p>
