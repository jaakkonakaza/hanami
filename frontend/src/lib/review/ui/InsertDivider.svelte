<script lang="ts">
	import PlusIcon from '@lucide/svelte/icons/plus';
	import { m } from '$lib/paraglide/messages';

	// Fine pointers reveal the control on hover; touch devices always show it.
	let { onInsert }: { onInsert: () => void } = $props();
</script>

<div class="group/divider flex items-center justify-center py-0.5">
	<span
		class="h-px flex-1 bg-transparent transition-colors pointer-fine:group-focus-within/divider:bg-surface-300-700 pointer-fine:group-hover/divider:bg-surface-300-700"
	></span>
	<button
		type="button"
		onclick={onInsert}
		class="relative z-20 mx-2 flex items-center gap-1 rounded-full border border-dashed border-surface-300-700 px-2.5 py-0.5 text-xs text-surface-800-200 transition hover:border-primary-500 hover:text-primary-700 focus-visible:opacity-100 dark:hover:border-primary-500 dark:hover:text-primary-400 pointer-fine:opacity-0 pointer-fine:group-hover/divider:opacity-100 pointer-fine:focus-visible:opacity-100"
	>
		<PlusIcon class="size-3" aria-hidden="true" />
		<span class="pointer-coarse:sr-only">{m.composer_add_comment_here()}</span>
	</button>
	<span
		class="h-px flex-1 bg-transparent transition-colors pointer-fine:group-focus-within/divider:bg-surface-300-700 pointer-fine:group-hover/divider:bg-surface-300-700"
	></span>
</div>
