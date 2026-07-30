<script lang="ts">
	import Undo2Icon from '@lucide/svelte/icons/undo-2';
	import { floatingSurfaceClass } from '$lib/components/floating-surface';
	import { m } from '$lib/paraglide/messages';
	import { cn } from '$lib/utils/tailwind';

	let { message, onundo }: { message: string; onundo: () => void } = $props();
</script>

<div
	class={cn(
		floatingSurfaceClass,
		'fixed right-4 bottom-[calc(1rem+env(safe-area-inset-bottom))] z-40 flex max-w-[calc(100vw-2rem)] items-center gap-3 p-3 text-sm'
	)}
	role="status"
>
	<span class="min-w-0">{message}</span>
	<button type="button" class="btn shrink-0 preset-tonal btn-sm" onclick={onundo}
		><Undo2Icon class="size-4" aria-hidden="true" />{m.review_undo()}</button
	>
</div>
