<script lang="ts">
	import { cn } from '$lib/utils/tailwind';

	let {
		title,
		body,
		bordered = true
	}: { title?: string; body?: string; bordered?: boolean } = $props();
</script>

<div
	class={cn(
		'p-10 text-center text-surface-600',
		bordered && 'rounded-2xl border border-surface-300-700'
	)}
>
	{#if title}
		<p class="font-medium">{title}</p>
	{/if}
	{#if body}
		<p class={cn(title && 'mt-1 text-sm')}>{body}</p>
	{/if}
</div>
