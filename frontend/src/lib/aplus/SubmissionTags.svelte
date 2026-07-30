<script lang="ts">
	import TagIcon from '@lucide/svelte/icons/tag';
	import { m } from '$lib/paraglide/messages';

	let { tags, compact = false }: { tags: string[]; compact?: boolean } = $props();
</script>

{#if tags.length > 0}
	<span
		class="flex min-w-0 flex-wrap items-center gap-1.5 text-xs text-surface-700-300"
		aria-label={m.submission_tags_label()}
	>
		<TagIcon class="size-3.5 shrink-0" aria-hidden="true" />
		{#if !compact}
			<span class="font-medium">{m.submission_tags_label()}</span>
		{/if}
		{#each tags as tag (tag)}
			<span
				class="max-w-48 truncate rounded-full border border-surface-300-700 bg-surface-100 px-2 py-0.5 font-medium dark:bg-surface-800"
				title={tag}
			>
				{tag}
			</span>
		{/each}
	</span>
{/if}
