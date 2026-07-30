<script lang="ts">
	import type { AplusUserTag as AplusUserTagData } from '$lib/aplus/user-tags';
	import { m } from '$lib/paraglide/messages';
	import AplusUserTag from './UserTag.svelte';
	import AplusUserTagDot from './UserTagDot.svelte';
	import MultiSelectCombobox from '$lib/components/MultiSelectCombobox.svelte';

	let {
		id,
		label,
		placeholder,
		tags,
		value = $bindable<string[]>([]),
		disabled = false,
		showSelected = true,
		closeOnSelect = false,
		compact = false,
		noResultsLabel,
		removeLabel,
		labelClass,
		onValueChange,
		class: className
	}: {
		id: string;
		label: string;
		placeholder: string;
		tags: AplusUserTagData[];
		value?: string[];
		disabled?: boolean;
		showSelected?: boolean;
		closeOnSelect?: boolean;
		compact?: boolean;
		noResultsLabel?: string;
		removeLabel?: (value: string) => string;
		labelClass?: string;
		onValueChange?: (next: string[]) => void;
		class?: string;
	} = $props();

	const tagBySlug = $derived(new Map(tags.map((tag) => [tag.slug, tag])));
	const options = $derived(
		tags.map((tag) => ({ value: tag.slug, label: tag.name, description: tag.description }))
	);
</script>

<MultiSelectCombobox
	{id}
	{label}
	{placeholder}
	{options}
	{value}
	{disabled}
	{showSelected}
	{closeOnSelect}
	{compact}
	{noResultsLabel}
	removeLabel={(option) =>
		removeLabel?.(option.label) ?? m.settings_remove_value({ value: option.label })}
	{labelClass}
	onValueChange={(next) => {
		value = next;
		onValueChange?.(next);
	}}
	class={className}
>
	{#snippet chip(option, remove)}
		<AplusUserTag
			tag={tagBySlug.get(option.value)}
			label={option.label}
			onremove={() => remove(option.value)}
			{disabled}
		/>
	{/snippet}
	{#snippet option(option)}
		{@const tag = tagBySlug.get(option.value)}
		<AplusUserTagDot {tag} class="mt-1" />
		<div class="min-w-0 flex-1">
			<div class="font-medium">{option.label}</div>
			{#if option.description && option.description !== option.label}
				<div class="truncate text-xs text-surface-500">{option.description}</div>
			{/if}
		</div>
	{/snippet}
</MultiSelectCombobox>
