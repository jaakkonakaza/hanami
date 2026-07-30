<script lang="ts">
	import MessageSquareTextIcon from '@lucide/svelte/icons/message-square-text';
	import { m } from '$lib/paraglide/messages';
	import type { Snippet } from 'svelte';

	let { trailing }: { trailing?: Snippet } = $props();
</script>

<span class="flex items-center gap-1.5 text-xs font-medium text-surface-700-300">
	<MessageSquareTextIcon class="size-3.5" aria-hidden="true" />
	{m.composer_comment_block_label()}
	{@render trailing?.()}
</span>
