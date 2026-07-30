<script lang="ts">
	import type { Snippet } from 'svelte';
	import { cn } from '$lib/utils/tailwind';

	type FieldContext = {
		id: string;
		describedBy: string | undefined;
	};

	let {
		id,
		label,
		hint,
		error,
		labelHidden = false,
		class: className,
		children
	}: {
		id: string;
		label: string;
		hint?: string;
		error?: string;
		labelHidden?: boolean;
		class?: string;
		children: Snippet<[FieldContext]>;
	} = $props();

	const hintId = $derived(hint ? `${id}-hint` : undefined);
	const errorId = $derived(error ? `${id}-error` : undefined);
	const describedBy = $derived([hintId, errorId].filter(Boolean).join(' ') || undefined);
</script>

<div class={cn('space-y-1', className)}>
	<label
		for={id}
		class={cn(
			'block text-xs font-medium text-surface-700 dark:text-surface-300',
			labelHidden && 'sr-only'
		)}
	>
		{label}
	</label>
	{@render children({ id, describedBy })}
	{#if hint}
		<p id={hintId} class="text-xs text-surface-600 dark:text-surface-400">{hint}</p>
	{/if}
	{#if error}
		<p id={errorId} class="text-xs text-error-700 dark:text-error-400" role="alert">{error}</p>
	{/if}
</div>
