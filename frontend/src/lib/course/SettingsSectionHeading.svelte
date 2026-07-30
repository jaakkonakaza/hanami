<script lang="ts">
	import CableIcon from '@lucide/svelte/icons/cable';
	import FileStackIcon from '@lucide/svelte/icons/files';
	import SlidersHorizontalIcon from '@lucide/svelte/icons/sliders-horizontal';
	import TagsIcon from '@lucide/svelte/icons/tags';
	import UsersRoundIcon from '@lucide/svelte/icons/users-round';
	import type { Snippet } from 'svelte';
	import { cn } from '$lib/utils/tailwind';

	type Section = 'general' | 'integration' | 'templates' | 'tags' | 'graders';

	let {
		id,
		section,
		title,
		intro,
		titleTrailing,
		compact = false
	}: {
		id: string;
		section: Section;
		title: string;
		intro?: string;
		titleTrailing?: Snippet;
		compact?: boolean;
	} = $props();

	const iconClass = 'size-4 shrink-0 text-surface-600-400';
</script>

<div class="min-w-0 flex-1 basis-64">
	<div class="flex flex-wrap items-center gap-2">
		<h3
			{id}
			class={cn(
				'flex items-center gap-2 font-semibold dark:text-surface-100',
				compact ? 'text-sm' : 'text-lg'
			)}
		>
			{#if section === 'general'}
				<SlidersHorizontalIcon class={iconClass} aria-hidden="true" />
			{:else if section === 'integration'}
				<CableIcon class={iconClass} aria-hidden="true" />
			{:else if section === 'templates'}
				<FileStackIcon class={iconClass} aria-hidden="true" />
			{:else if section === 'tags'}
				<TagsIcon class={iconClass} aria-hidden="true" />
			{:else}
				<UsersRoundIcon class={iconClass} aria-hidden="true" />
			{/if}
			<span>{title}</span>
		</h3>
		{@render titleTrailing?.()}
	</div>
	{#if intro}
		<p class={cn('mt-1 text-surface-700-300', compact ? 'text-xs' : 'text-sm')}>{intro}</p>
	{/if}
</div>
