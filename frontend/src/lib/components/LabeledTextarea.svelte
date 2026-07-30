<script lang="ts">
	import FormField from '$lib/components/FormField.svelte';
	import { cn } from '$lib/utils/tailwind';

	const id = $props.id();

	let {
		label,
		value = $bindable(),
		rows = 2,
		disabled = false,
		placeholder,
		maxlength,
		hint,
		error,
		class: className,
		textareaClass
	}: {
		label: string;
		value: string;
		rows?: number;
		disabled?: boolean;
		placeholder?: string;
		maxlength?: number;
		hint?: string;
		error?: string;
		class?: string;
		textareaClass?: string;
	} = $props();
</script>

<FormField {id} {label} {hint} {error} class={cn('min-w-0', className)}>
	{#snippet children({ id: fieldId, describedBy })}
		<textarea
			id={fieldId}
			aria-describedby={describedBy}
			aria-invalid={error ? 'true' : undefined}
			bind:value
			{rows}
			{disabled}
			{placeholder}
			{maxlength}
			class={cn(
				'input min-h-20 w-full resize-y overflow-auto bg-surface-50-950 px-3 py-2 text-sm leading-relaxed disabled:opacity-50',
				textareaClass
			)}></textarea>
	{/snippet}
</FormField>

<style>
	textarea {
		field-sizing: content;
		max-height: 16rem;
	}
</style>
