<script lang="ts">
	import { Portal, Tooltip } from '@skeletonlabs/skeleton-svelte';
	import type { Snippet } from 'svelte';
	import type { HTMLAttributes } from 'svelte/elements';
	import { floatingSurfaceClass } from '$lib/components/floating-surface';
	import { cn } from '$lib/utils/tailwind';

	// The trigger snippet receives the tooltip attributes and spreads them on
	// its own element, preserving the caller's markup and classes.
	let {
		text,
		placement = 'top',
		openDelay = 400,
		trigger,
		content,
		contentClass,
		onOpenChange
	}: {
		text?: string;
		placement?: 'top' | 'bottom' | 'left' | 'right';
		openDelay?: number;
		trigger: Snippet<[HTMLAttributes<HTMLElement>]>;
		/** Rich content in place of the plain `text` line, e.g. a hover card. */
		content?: Snippet;
		contentClass?: string;
		/** Fires on open/close so callers can lazy-load `content`'s data. */
		onOpenChange?: (open: boolean) => void;
	} = $props();
</script>

<Tooltip
	positioning={{ placement }}
	{openDelay}
	closeDelay={100}
	onOpenChange={(details) => onOpenChange?.(details.open)}
>
	<Tooltip.Trigger>
		{#snippet element(attributes)}
			{@render trigger(attributes as HTMLAttributes<HTMLElement>)}
		{/snippet}
	</Tooltip.Trigger>
	<Portal>
		<Tooltip.Positioner class="z-50!">
			<Tooltip.Content
				class={cn(
					floatingSurfaceClass,
					'max-w-64 card px-2 py-1 text-xs text-surface-950-50',
					contentClass
				)}
			>
				{#if content}
					{@render content()}
				{:else}
					{text}
				{/if}
			</Tooltip.Content>
		</Tooltip.Positioner>
	</Portal>
</Tooltip>
