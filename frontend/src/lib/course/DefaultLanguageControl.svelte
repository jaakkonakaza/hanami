<script lang="ts">
	import { SegmentedControl } from '@skeletonlabs/skeleton-svelte';
	import {
		segmentedControlClass,
		segmentedIndicatorClass,
		segmentedItemClass,
		segmentedItemTextClass
	} from '$lib/components/segmented-control';
	import { cn } from '$lib/utils/tailwind';

	let {
		id,
		label,
		hint,
		languages,
		value,
		disabled = false,
		onValueChange
	}: {
		id: string;
		label: string;
		hint: string;
		languages: string[];
		value: string;
		disabled?: boolean;
		onValueChange: (value: string) => void;
	} = $props();
</script>

<div {id}>
	<SegmentedControl
		{value}
		{disabled}
		aria-describedby={`${id}-hint`}
		onValueChange={(details) => {
			if (details.value) onValueChange(details.value);
		}}
	>
		<SegmentedControl.Label class="mb-1 block text-sm font-medium text-surface-700-300">
			{label}
		</SegmentedControl.Label>
		<SegmentedControl.Control
			class={cn(segmentedControlClass, 'relative grid h-10 w-full')}
			style={`grid-template-columns: repeat(${languages.length}, minmax(0, 1fr));`}
		>
			<SegmentedControl.Indicator class={segmentedIndicatorClass} />
			{#each languages as language (language)}
				<SegmentedControl.Item
					value={language}
					class={cn(segmentedItemClass, 'z-10 h-8 min-w-0 px-2 py-0 text-sm')}
				>
					<SegmentedControl.ItemText class={cn(segmentedItemTextClass, 'block truncate')}>
						{language}
					</SegmentedControl.ItemText>
					<SegmentedControl.ItemHiddenInput />
				</SegmentedControl.Item>
			{/each}
		</SegmentedControl.Control>
		<p id={`${id}-hint`} class="mt-1 text-xs text-surface-600-400">{hint}</p>
	</SegmentedControl>
</div>
