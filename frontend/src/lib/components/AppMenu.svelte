<script lang="ts">
	import {
		Popover,
		Portal,
		usePopover,
		type PopoverRootProps
	} from '@skeletonlabs/skeleton-svelte';
	import type { Snippet } from 'svelte';
	import { floatingSurfaceClass } from '$lib/components/floating-surface';
	import { cn } from '$lib/utils/tailwind';

	let {
		open = $bindable(false),
		trigger,
		triggerClass,
		triggerTitle,
		triggerAriaLabel,
		triggerElement = $bindable(null),
		triggerDisabled = false,
		menu = true,
		closeOnSelect = true,
		positioning,
		contentClass,
		children
	}: {
		open?: boolean;
		trigger: Snippet;
		triggerClass?: string;
		triggerTitle?: string;
		triggerAriaLabel?: string;
		triggerElement?: HTMLButtonElement | null;
		triggerDisabled?: boolean;
		menu?: boolean;
		closeOnSelect?: boolean;
		positioning?: PopoverRootProps['positioning'];
		contentClass?: string;
		children: Snippet;
	} = $props();

	// Controlling the Zag machine from its prop-tracking effect corrupts Svelte's batch state.
	let machineOpen = false;
	const id = $props.id();
	const triggerId = `${id}-trigger`;
	const popover = usePopover(() => ({
		id,
		ids: { trigger: triggerId },
		positioning: { placement: 'bottom-start', gutter: 4, ...positioning },
		onOpenChange: (details) => {
			machineOpen = details.open;
			open = details.open;
		}
	}));

	// Zag flushes synchronously, so external state changes leave the reactive effect first.
	$effect(() => {
		const shouldOpen = open;
		if (shouldOpen === machineOpen) return;
		queueMicrotask(() => {
			if (open !== shouldOpen || machineOpen === shouldOpen) return;
			machineOpen = shouldOpen;
			popover().setOpen(shouldOpen);
		});
	});

	function onContentClick(event: MouseEvent) {
		if (!closeOnSelect) return;
		if ((event.target as HTMLElement).closest('[role="menuitem"]') === null) return;
		// Close before navigation detaches the portal from Zag's dismissable layer.
		machineOpen = false;
		popover().setOpen(false);
	}

	function onContentKeydown(event: KeyboardEvent) {
		if (!['ArrowDown', 'ArrowUp', 'Home', 'End'].includes(event.key)) return;
		const items = [
			...(event.currentTarget as HTMLElement).querySelectorAll<HTMLElement>(
				'[role="menuitem"]:not(:disabled):not([aria-disabled="true"])'
			)
		];
		if (items.length === 0) return;
		event.preventDefault();
		const current = items.indexOf(document.activeElement as HTMLElement);
		const next =
			event.key === 'ArrowDown'
				? (current + 1) % items.length
				: event.key === 'ArrowUp'
					? current <= 0
						? items.length - 1
						: current - 1
					: event.key === 'Home'
						? 0
						: items.length - 1;
		items[next].focus();
	}
</script>

<Popover.Provider value={popover}>
	<Popover.Trigger class={triggerClass} title={triggerTitle} disabled={triggerDisabled}>
		{#snippet element(attributes)}
			<button
				{...attributes}
				bind:this={triggerElement}
				type="button"
				aria-label={triggerAriaLabel}
			>
				{@render trigger()}
			</button>
		{/snippet}
	</Popover.Trigger>
	<Portal>
		<Popover.Positioner class="z-50!">
			<Popover.Content
				aria-labelledby={triggerId}
				class={cn(floatingSurfaceClass, menu && 'py-1', contentClass)}
			>
				{#if menu}
					<div role="menu" tabindex="-1" onclick={onContentClick} onkeydown={onContentKeydown}>
						{@render children()}
					</div>
				{:else}
					{@render children()}
				{/if}
			</Popover.Content>
		</Popover.Positioner>
	</Portal>
</Popover.Provider>
