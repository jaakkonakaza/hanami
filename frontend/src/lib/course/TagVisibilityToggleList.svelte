<script lang="ts">
	import EyeOffIcon from '@lucide/svelte/icons/eye-off';
	import type { AplusUserTag } from '$lib/aplus/user-tags';
	import { cn } from '$lib/utils/tailwind';
	import AplusUserTagComponent from '$lib/aplus/UserTag.svelte';

	let {
		tags,
		value = $bindable<string[]>([]),
		disabled = false,
		enableLabel,
		disableLabel,
		onValueChange,
		class: className
	}: {
		tags: AplusUserTag[];
		value?: string[];
		disabled?: boolean;
		enableLabel: (name: string) => string;
		disableLabel: (name: string) => string;
		onValueChange?: (next: string[]) => boolean | void;
		class?: string;
	} = $props();

	function toggle(slug: string) {
		const next = value.includes(slug)
			? value.filter((candidate) => candidate !== slug)
			: tags.filter((tag) => value.includes(tag.slug) || tag.slug === slug).map((tag) => tag.slug);
		if (onValueChange?.(next) === false) return;
		value = next;
	}
</script>

<div class={cn('flex flex-wrap gap-2', className)}>
	{#each tags as tag (tag.slug)}
		{@const enabled = value.includes(tag.slug)}
		<AplusUserTagComponent
			{tag}
			appearance={enabled ? 'filled' : 'outlined'}
			pressed={enabled}
			ariaLabel={enabled ? disableLabel(tag.name) : enableLabel(tag.name)}
			{disabled}
			class="px-2.5 py-1"
			onclick={() => toggle(tag.slug)}
		>
			{#snippet leading()}
				{#if !enabled}
					<EyeOffIcon class="size-3.5 shrink-0" aria-hidden="true" />
				{/if}
			{/snippet}
		</AplusUserTagComponent>
	{/each}
</div>
