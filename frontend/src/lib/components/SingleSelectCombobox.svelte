<script lang="ts">
	import {
		Combobox,
		Portal,
		type ComboboxRootProps,
		useListCollection
	} from '@skeletonlabs/skeleton-svelte';
	import type { Snippet } from 'svelte';
	import {
		comboboxContentClass,
		comboboxControlClass,
		comboboxInputClass,
		comboboxItemClass,
		comboboxLabelClass,
		comboboxPositionerClass,
		comboboxTriggerClass
	} from '$lib/components/combobox';
	import { cn } from '$lib/utils/tailwind';

	export type SingleSelectOption = {
		value: string;
		label: string;
	};

	let {
		label,
		labelHidden = false,
		labelContent,
		placeholder,
		options,
		value,
		onchange,
		disabled = false,
		compact = false,
		readonlyInput = false,
		class: className,
		labelClass,
		controlClass,
		inputClass,
		triggerClass,
		trigger,
		beforeControl,
		option: optionContent,
		matches = (option, query) => option.label.toLowerCase().includes(query),
		emptyFilterFallback = false
	}: {
		label: string;
		labelHidden?: boolean;
		labelContent?: Snippet;
		placeholder: string;
		options: ReadonlyArray<SingleSelectOption>;
		value: string;
		onchange: (value: string) => void;
		disabled?: boolean;
		compact?: boolean;
		readonlyInput?: boolean;
		class?: string;
		labelClass?: string;
		controlClass?: string;
		inputClass?: string;
		triggerClass?: string;
		trigger?: Snippet;
		beforeControl?: Snippet;
		option?: Snippet<[SingleSelectOption]>;
		matches?: (option: SingleSelectOption, query: string) => boolean;
		emptyFilterFallback?: boolean;
	} = $props();

	let filteredOptions = $derived(options);
	const optionCollection = $derived(
		useListCollection({
			items: filteredOptions,
			itemToString: (item) => item.label,
			itemToValue: (item) => item.value
		})
	);

	const onInputValueChange: ComboboxRootProps['onInputValueChange'] = (event) => {
		const query = event.inputValue.trim().toLowerCase();
		const filtered = query ? options.filter((option) => matches(option, query)) : options;
		filteredOptions = emptyFilterFallback && filtered.length === 0 ? options : filtered;
	};
</script>

<Combobox
	class={className}
	collection={optionCollection}
	value={value ? [value] : []}
	{disabled}
	openOnClick
	allowCustomValue={false}
	{placeholder}
	inputBehavior="autohighlight"
	positioning={{ sameWidth: true, placement: 'bottom-start' }}
	{onInputValueChange}
	onOpenChange={() => (filteredOptions = options)}
	onValueChange={(details) => onchange(details.value[0] ?? '')}
>
	<Combobox.Label class={cn(labelHidden ? 'sr-only' : comboboxLabelClass, labelClass)}>
		{#if labelContent}{@render labelContent()}{:else}{label}{/if}
	</Combobox.Label>
	{#if beforeControl}{@render beforeControl()}{/if}
	<Combobox.Control
		class={cn(comboboxControlClass, compact ? 'h-9 px-2' : 'h-10 px-3', controlClass)}
	>
		<Combobox.Input
			readonly={readonlyInput}
			class={cn(
				comboboxInputClass,
				readonlyInput && 'cursor-pointer caret-transparent',
				inputClass
			)}
		/>
		{#if trigger}
			<Combobox.Trigger type="button" class={cn(comboboxTriggerClass, triggerClass)}>
				{@render trigger()}
			</Combobox.Trigger>
		{:else}
			<Combobox.Trigger type="button" class={cn(comboboxTriggerClass, triggerClass)} />
		{/if}
	</Combobox.Control>
	<Portal>
		<Combobox.Positioner class={comboboxPositionerClass}>
			<Combobox.Content class={comboboxContentClass}>
				{#each filteredOptions as option (option.value)}
					<Combobox.Item item={option} class={cn('flex items-start gap-2', comboboxItemClass)}>
						{#if optionContent}
							{@render optionContent(option)}
						{:else}
							<Combobox.ItemText class="min-w-0 grow">{option.label}</Combobox.ItemText>
						{/if}
						<Combobox.ItemIndicator class="mt-0.5 ml-auto shrink-0 text-primary-500" />
					</Combobox.Item>
				{/each}
			</Combobox.Content>
		</Combobox.Positioner>
	</Portal>
</Combobox>
