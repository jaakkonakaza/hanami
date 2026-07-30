<script lang="ts">
	import type { AplusUserTag } from '$lib/aplus/user-tags';
	import { APLUS_USER_TAG_DOT_FALLBACK, aplusUserTagColors } from '$lib/aplus/user-tags';
	import { cn } from '$lib/utils/tailwind';

	let { tag, class: className }: { tag?: AplusUserTag | null; class?: string } = $props();

	const colors = $derived(aplusUserTagColors(tag, APLUS_USER_TAG_DOT_FALLBACK));
</script>

<span
	class={cn('size-2 shrink-0 rounded-full', className)}
	style:background-color={colors.backgroundColor}
	aria-hidden="true"
></span>
