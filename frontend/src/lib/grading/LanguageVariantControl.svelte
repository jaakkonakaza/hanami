<script lang="ts">
	import { SegmentedControl } from '@skeletonlabs/skeleton-svelte';
	import {
		segmentedControlClass,
		segmentedIndicatorClass,
		segmentedItemClass,
		segmentedItemTextClass
	} from '$lib/components/segmented-control';
	import { m } from '$lib/paraglide/messages';
	import { getLocale } from '$lib/paraglide/runtime';
	import { languageName } from '$lib/utils/language';
	import { cn } from '$lib/utils/tailwind';

	let {
		label,
		languages,
		value,
		onchange,
		missing,
		density = 'comfortable',
		class: className
	}: {
		/** Names the control for screen readers; the visible label is the language list itself. */
		label: string;
		languages: string[];
		value: string;
		onchange: (value: string) => void;
		/** Languages still missing required text, marked with a warning dot. */
		missing?: Set<string>;
		/** `compact` shows uppercase language codes in a toolbar; `comfortable` shows full names. */
		density?: 'compact' | 'comfortable';
		class?: string;
	} = $props();

	const locale = getLocale();
	const compact = $derived(density === 'compact');
</script>

<SegmentedControl
	{value}
	onValueChange={(details) => {
		if (details.value && details.value !== value) onchange(details.value);
	}}
>
	<SegmentedControl.Label class="sr-only">{label}</SegmentedControl.Label>
	<SegmentedControl.Control
		class={cn(
			segmentedControlClass,
			'relative grid',
			compact ? 'h-8 rounded-lg' : 'h-9',
			className
		)}
		style={`grid-template-columns: repeat(${languages.length}, minmax(0, 1fr));`}
	>
		<SegmentedControl.Indicator class={segmentedIndicatorClass} />
		{#each languages as language (language)}
			<SegmentedControl.Item
				value={language}
				title={compact ? languageName(language, locale) : undefined}
				class={cn(
					segmentedItemClass,
					'z-10 min-w-0',
					compact
						? 'h-6 min-w-9 px-2 py-0 text-[10px] font-semibold uppercase'
						: 'gap-1.5 px-3 py-1 text-sm'
				)}
			>
				<SegmentedControl.ItemText
					class={cn(segmentedItemTextClass, 'inline-flex items-center gap-1.5 truncate')}
				>
					{compact ? language : languageName(language, locale)}
					{#if missing?.has(language)}
						<span class="size-1.5 shrink-0 rounded-full bg-warning-500" aria-hidden="true"></span>
						<span class="sr-only">
							{m.rubrics_language_incomplete({ language: languageName(language, locale) })}
						</span>
					{/if}
				</SegmentedControl.ItemText>
				<SegmentedControl.ItemHiddenInput />
			</SegmentedControl.Item>
		{/each}
	</SegmentedControl.Control>
</SegmentedControl>
