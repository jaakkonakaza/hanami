<script lang="ts">
	import { Listbox, useListCollection } from '@skeletonlabs/skeleton-svelte';
	import StarIcon from '@lucide/svelte/icons/star';
	import PointBadge from '$lib/aplus/PointBadge.svelte';
	import { m } from '$lib/paraglide/messages';
	import type { SubmissionItem } from '$lib/submissions/model/submission-item';

	type Props = {
		items: SubmissionItem[];
		value?: string | null;
		onSelect: (value: string) => void;
		placeholder?: string;
	};

	let { items, value = $bindable(null), onSelect, placeholder }: Props = $props();

	let filter = $state('');

	const filteredItems = $derived.by(() => {
		if (!filter) return items;
		const needle = filter.toLowerCase();
		const matches = items.filter((item) =>
			`${item.label} ${item.group}`.toLowerCase().includes(needle)
		);
		return matches.length > 0 ? matches : items;
	});

	const collection = $derived(
		useListCollection({
			items: filteredItems,
			itemToString: (item) => item.label,
			itemToValue: (item) => item.value,
			groupBy: (item) => item.group
		})
	);
</script>

<Listbox
	class="w-full max-w-md"
	{collection}
	value={value === null ? [] : [value]}
	onValueChange={(details) => {
		const selected = details.value[0];
		if (selected === undefined) return;
		value = selected;
		onSelect(selected);
	}}
>
	<Listbox.Label class="sr-only">{m.code_versions_label()}</Listbox.Label>
	{#if placeholder !== undefined}
		<Listbox.Input {placeholder} oninput={(event) => (filter = event.currentTarget.value)} />
	{/if}
	<Listbox.Content class="border-0! bg-transparent! p-0! shadow-none!">
		{#each collection.group() as [group, groupItems] (group)}
			<Listbox.ItemGroup>
				<Listbox.ItemGroupLabel class="px-2 pt-2 pb-1 text-xs font-semibold text-surface-800-200">
					{group}
				</Listbox.ItemGroupLabel>
				{#each groupItems as item (item.value)}
					<Listbox.Item
						{item}
						class="rounded-md border-0! px-2 py-1.5 text-surface-900-100 data-[highlighted]:bg-surface-200-800 data-[state=checked]:bg-primary-100 dark:data-[state=checked]:bg-primary-950"
					>
						<Listbox.ItemText>{item.label}</Listbox.ItemText>
						<span class="flex shrink-0 items-center gap-1">
							{#if item.isBest}
								<span title={m.code_versions_best_badge()}>
									<StarIcon
										class="size-4 fill-primary-500 text-primary-800 dark:fill-primary-400 dark:text-primary-300"
										aria-hidden="true"
									/>
									<span class="sr-only">{m.code_versions_best_badge()}</span>
								</span>
							{/if}
							<PointBadge points={item.points} maxPoints={item.maxPoints} />
						</span>
					</Listbox.Item>
				{/each}
			</Listbox.ItemGroup>
		{/each}
	</Listbox.Content>
</Listbox>
