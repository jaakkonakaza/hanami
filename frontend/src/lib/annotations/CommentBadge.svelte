<script lang="ts">
	import MessageSquareIcon from '@lucide/svelte/icons/message-square';
	import AppTooltip from '$lib/components/AppTooltip.svelte';
	import { cn, tooltipPill } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';

	const { count }: { count: number } = $props();

	const label = $derived(m.code_tree_comment_count({ count }));
</script>

<AppTooltip text={label}>
	{#snippet trigger(attributes)}
		<span
			{...attributes}
			aria-label={label}
			class={cn(tooltipPill, 'gap-1 bg-surface-200-800 text-surface-800-200')}
		>
			<MessageSquareIcon class="size-[1.1em] shrink-0" aria-hidden="true" />
			{count}
		</span>
	{/snippet}
</AppTooltip>
