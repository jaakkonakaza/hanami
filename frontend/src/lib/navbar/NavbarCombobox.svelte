<script lang="ts">
	import ChevronsUpDownIcon from '@lucide/svelte/icons/chevrons-up-down';
	import type { Snippet } from 'svelte';
	import SingleSelectCombobox, {
		type SingleSelectOption
	} from '$lib/components/SingleSelectCombobox.svelte';
	import { cn } from '$lib/utils/tailwind';

	let {
		label,
		placeholder,
		options,
		value,
		onchange,
		option,
		action,
		class: className
	}: {
		label: string;
		placeholder: string;
		options: ReadonlyArray<SingleSelectOption>;
		value: string;
		onchange: (value: string) => void;
		option?: Snippet<[SingleSelectOption]>;
		action?: Snippet;
		class?: string;
	} = $props();
</script>

{#snippet trigger()}
	<ChevronsUpDownIcon
		class="size-3.5 shrink-0 text-surface-700"
		aria-hidden="true"
		data-navbar-combobox-toggle
	/>
{/snippet}

<div
	class={cn('flex w-80 max-w-[44vw] min-w-0 items-center gap-0.5 max-sm:w-48', className)}
	data-navbar-combobox
>
	<SingleSelectCombobox
		class="min-w-0 grow"
		{label}
		labelHidden
		{placeholder}
		{options}
		{value}
		{onchange}
		readonlyInput
		compact
		controlClass="border-transparent bg-transparent transition-colors hover:bg-primary-100 focus-within:border-transparent focus-within:ring-0"
		inputClass="w-0 pr-7! text-surface-950! dark:text-surface-950!"
		triggerClass="text-surface-700 hover:bg-primary-100"
		{trigger}
		{option}
	/>
	{#if action}{@render action()}{/if}
</div>
