<script lang="ts">
	import type { Snippet } from 'svelte';
	import { cn } from '$lib/utils/tailwind';

	let {
		href,
		target,
		rel,
		reload = false,
		onclick,
		danger = false,
		disabled = false,
		class: className,
		children
	}: {
		href?: string;
		target?: '_blank' | '_self';
		rel?: string;
		reload?: boolean;
		onclick?: () => void;
		danger?: boolean;
		disabled?: boolean;
		class?: string;
		children: Snippet;
	} = $props();

	const classes = $derived(
		cn(
			'block w-full px-3 py-1.5 text-left text-sm hover:bg-surface-100 dark:hover:bg-surface-800',
			disabled && 'pointer-events-none opacity-40',
			danger ? 'text-error-700 dark:text-error-400' : 'text-surface-800-200',
			className
		)
	);

	function handleLinkClick(event: MouseEvent) {
		if (disabled) {
			event.preventDefault();
			event.stopPropagation();
			return;
		}
		onclick?.();
	}
</script>

{#if href !== undefined}
	<a
		{href}
		{target}
		{rel}
		data-sveltekit-reload={reload ? '' : undefined}
		onclick={handleLinkClick}
		role="menuitem"
		aria-disabled={disabled || undefined}
		tabindex={disabled ? -1 : undefined}
		class={classes}
	>
		{@render children()}
	</a>
{:else}
	<button type="button" {onclick} role="menuitem" class={classes} {disabled}>
		{@render children()}
	</button>
{/if}
