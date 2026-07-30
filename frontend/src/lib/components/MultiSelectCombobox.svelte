<script lang="ts">
	import XIcon from '@lucide/svelte/icons/x';
	import {
		Combobox,
		Portal,
		type ComboboxRootProps,
		useListCollection
	} from '@skeletonlabs/skeleton-svelte';
	import type { Snippet } from 'svelte';
	import { cn } from '$lib/utils/tailwind';
	import {
		comboboxContentClass,
		comboboxControlClass,
		comboboxInputClass,
		comboboxItemClass,
		comboboxLabelClass,
		comboboxPositionerClass,
		comboboxTriggerClass
	} from './combobox';

	export type MultiSelectOption = {
		value: string;
		label: string;
		description?: string;
	};

	let {
		id,
		label,
		placeholder,
		options,
		value = $bindable<string[]>([]),
		disabled = false,
		chip,
		option: optionContent,
		showSelected = true,
		closeOnSelect = false,
		compact = false,
		allowCustomValue = false,
		minimumSelected = 0,
		sanitizeValue,
		validateCustomValue,
		customValueLabel,
		noResultsLabel,
		removeLabel,
		labelClass,
		onValueChange,
		class: className
	}: {
		id: string;
		label: string;
		placeholder: string;
		options: MultiSelectOption[];
		value?: string[];
		disabled?: boolean;
		chip?: Snippet<[MultiSelectOption, (value: string) => void]>;
		option?: Snippet<[MultiSelectOption]>;
		showSelected?: boolean;
		closeOnSelect?: boolean;
		compact?: boolean;
		allowCustomValue?: boolean;
		minimumSelected?: number;
		sanitizeValue?: (value: string) => string;
		validateCustomValue?: (value: string) => boolean;
		customValueLabel?: (value: string) => string;
		noResultsLabel?: string;
		removeLabel: (option: MultiSelectOption) => string;
		labelClass?: string;
		onValueChange?: (next: string[]) => void;
		class?: string;
	} = $props();

	let filteredOptions = $derived(options);
	let inputValue = $state('');

	const collection = $derived(
		useListCollection({
			items: filteredOptions,
			itemToString: (item) => item.label,
			itemToValue: (item) => item.value
		})
	);

	const selectedOptions = $derived(
		value
			.map(
				(slug) =>
					options.find((option) => option.value === slug) ??
					(allowCustomValue ? { value: slug, label: slug } : undefined)
			)
			.filter((option): option is MultiSelectOption => option !== undefined)
	);
	const normalizedInput = $derived(sanitizeValue ? sanitizeValue(inputValue) : inputValue);
	const validCustomInput = $derived(
		allowCustomValue &&
			filteredOptions.length === 0 &&
			normalizedInput.length > 0 &&
			(validateCustomValue?.(normalizedInput) ?? true)
	);

	const onInputValueChange: ComboboxRootProps['onInputValueChange'] = (event) => {
		inputValue = event.inputValue;
		const query = event.inputValue.trim().toLowerCase();
		filteredOptions = query
			? options.filter(
					(option) =>
						option.label.toLowerCase().includes(query) ||
						option.value.toLowerCase().includes(query) ||
						(option.description?.toLowerCase().includes(query) ?? false)
				)
			: options;
	};

	function remove(slug: string) {
		if (value.length <= minimumSelected) return;
		const next = value.filter((candidate) => candidate !== slug);
		value = next;
		onValueChange?.(next);
	}

	function addCustomInput(event: KeyboardEvent) {
		if (event.key !== 'Enter' || !validCustomInput) return;
		event.preventDefault();
		event.stopPropagation();
		const next = [...new Set([...value, normalizedInput])];
		value = next;
		inputValue = '';
		filteredOptions = options;
		onValueChange?.(next);
	}
</script>

<div class={cn('space-y-2', className)}>
	<Combobox
		{collection}
		{value}
		multiple
		{closeOnSelect}
		{disabled}
		ids={{ label: id }}
		openOnClick
		{allowCustomValue}
		{inputValue}
		{placeholder}
		inputBehavior="autohighlight"
		positioning={{ sameWidth: true, placement: 'bottom-start', gutter: 4 }}
		{onInputValueChange}
		onValueChange={(details) => {
			const next = [
				...new Set(
					details.value
						.map((candidate) => (sanitizeValue ? sanitizeValue(candidate) : candidate))
						.filter(
							(candidate) =>
								options.some((option) => option.value === candidate) ||
								(allowCustomValue && (validateCustomValue?.(candidate) ?? true))
						)
				)
			];
			if (next.length < minimumSelected) return;
			value = next;
			onValueChange?.(next);
		}}
	>
		<Combobox.Label class={cn(comboboxLabelClass, labelClass)}>
			{label}
		</Combobox.Label>
		{#if showSelected && selectedOptions.length > 0}
			<div class="mb-2 flex flex-wrap gap-1.5" aria-live="polite">
				{#each selectedOptions as selectedOption (selectedOption.value)}
					{#if chip}
						{@render chip(selectedOption, remove)}
					{:else}
						{@const removeOptionLabel = removeLabel(selectedOption)}
						<span
							class="inline-flex h-8 items-center gap-1 rounded-full bg-surface-200-800 pr-1 pl-2.5 text-xs font-medium"
						>
							{selectedOption.label}
							<button
								type="button"
								class="inline-flex size-6 shrink-0 items-center justify-center rounded-full text-surface-600-400 transition-colors hover:bg-surface-300-700 hover:text-surface-950-50 disabled:pointer-events-none disabled:opacity-40"
								aria-label={removeOptionLabel}
								title={removeOptionLabel}
								onclick={() => remove(selectedOption.value)}
								disabled={disabled || value.length <= minimumSelected}
							>
								<XIcon class="size-3.5" aria-hidden="true" />
							</button>
						</span>
					{/if}
				{/each}
			</div>
		{/if}
		<Combobox.Control
			class={cn(
				comboboxControlClass,
				compact
					? 'h-10 min-h-10 rounded-lg px-3 md:h-5 md:min-h-0 md:rounded-full md:px-2'
					: 'h-10 rounded-lg px-3'
			)}
		>
			<Combobox.Input
				class={cn(comboboxInputClass, compact && 'md:text-xs! md:leading-none')}
				onkeydown={addCustomInput}
			/>
			<Combobox.Trigger
				type="button"
				class={cn(
					comboboxTriggerClass,
					compact ? 'size-7 rounded p-1 md:-mr-1 md:size-4 md:rounded-full md:p-0' : 'rounded p-1'
				)}
			/>
		</Combobox.Control>
		<Portal>
			<Combobox.Positioner class={comboboxPositionerClass}>
				<Combobox.Content class={comboboxContentClass}>
					{#each filteredOptions as option (option.value)}
						<Combobox.Item item={option} class={cn('flex items-start gap-2', comboboxItemClass)}>
							{#if optionContent}
								{@render optionContent(option)}
							{:else}
								<div class="min-w-0 flex-1">
									<Combobox.ItemText class="font-medium">{option.label}</Combobox.ItemText>
									{#if option.description}
										<div class="truncate text-xs text-surface-500">{option.description}</div>
									{/if}
								</div>
							{/if}
							<Combobox.ItemIndicator class="mt-0.5 text-primary-500" />
						</Combobox.Item>
					{/each}
					{#if filteredOptions.length === 0}
						<div class="px-3 py-2 text-sm text-surface-500" role="status">
							{validCustomInput && customValueLabel
								? customValueLabel(normalizedInput)
								: noResultsLabel}
						</div>
					{/if}
				</Combobox.Content>
			</Combobox.Positioner>
		</Portal>
	</Combobox>
</div>
