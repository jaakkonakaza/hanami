<script lang="ts">
	import FilterIcon from '@lucide/svelte/icons/filter';
	import { m } from '$lib/paraglide/messages';
	import { cn } from '$lib/utils/tailwind';
	import type { AplusUserTag as AplusUserTagData } from './user-tags';
	import AplusUserTag from './UserTag.svelte';
	import AplusUserTagCombobox from './UserTagCombobox.svelte';

	let {
		id,
		tags,
		baseSlugs = [],
		activeSlugs = [],
		onToggle,
		class: className,
		comboboxClass = 'min-w-36 flex-1'
	}: {
		id: string;
		tags: AplusUserTagData[];
		baseSlugs?: readonly string[];
		activeSlugs?: readonly string[];
		onToggle: (slug: string) => void;
		class?: string;
		comboboxClass?: string;
	} = $props();

	const tagsBySlug = $derived(new Map(tags.map((tag) => [tag.slug, tag])));
	const chipSlugs = $derived.by(() => {
		const slugs = [...baseSlugs];
		for (const slug of activeSlugs) {
			if (!slugs.includes(slug)) slugs.push(slug);
		}
		return slugs;
	});
	const addableTags = $derived(tags.filter((tag) => !chipSlugs.includes(tag.slug)));
</script>

{#if chipSlugs.length > 0 || addableTags.length > 0}
	<div
		class={cn('flex flex-wrap items-center gap-1', className)}
		role="group"
		aria-label={m.students_filter_by_tag()}
	>
		<FilterIcon class="text-surface-700-400 size-3.5" aria-hidden="true" />
		{#each chipSlugs as slug (slug)}
			{@const tag = tagsBySlug.get(slug)}
			{@const active = activeSlugs.includes(slug)}
			<AplusUserTag
				{tag}
				label={tag?.name ?? slug}
				appearance={active ? 'filled' : 'outlined'}
				pressed={active}
				onclick={() => onToggle(slug)}
			/>
		{/each}
		{#if addableTags.length > 0}
			<AplusUserTagCombobox
				{id}
				label={m.students_filter_by_tag()}
				placeholder={m.students_add_filter()}
				tags={addableTags}
				value={[]}
				showSelected={false}
				closeOnSelect
				compact
				labelClass="sr-only"
				class={comboboxClass}
				onValueChange={(next) => {
					const selected = next.at(-1);
					if (selected) onToggle(selected);
				}}
			/>
		{/if}
	</div>
{/if}
