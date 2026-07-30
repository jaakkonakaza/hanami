<script lang="ts">
	import XIcon from '@lucide/svelte/icons/x';
	import type { Snippet } from 'svelte';
	import type { HTMLAttributes } from 'svelte/elements';
	import type { AplusUserTag as AplusUserTagData } from '$lib/aplus/user-tags';
	import { aplusUserTagColors } from '$lib/aplus/user-tags';
	import { cn } from '$lib/utils/tailwind';
	import AppTooltip from '$lib/components/AppTooltip.svelte';

	let {
		tag,
		label,
		appearance = 'filled',
		leading,
		onclick,
		onremove,
		removeLabel,
		ariaLabel,
		pressed,
		disabled = false,
		class: className
	}: {
		tag?: AplusUserTagData | null;
		label?: string;
		appearance?: 'filled' | 'outlined';
		leading?: Snippet;
		onclick?: (event: MouseEvent) => void;
		onremove?: () => void;
		removeLabel?: string;
		ariaLabel?: string;
		pressed?: boolean;
		disabled?: boolean;
		class?: string;
	} = $props();

	const colors = $derived(aplusUserTagColors(tag));
	const displayLabel = $derived(label ?? tag?.name ?? tag?.slug ?? '');
	const tooltipText = $derived(tag?.description || displayLabel);
	const interactive = $derived(onclick !== undefined);
	const tagClass = $derived(
		cn(
			'inline-flex items-center justify-center gap-1.5 rounded-full border px-2 py-0.5 text-center text-xs leading-none font-medium transition-[background-color,color,border-color,box-shadow,opacity]',
			appearance === 'filled' ? 'border-transparent' : 'bg-transparent text-surface-700-300',
			interactive &&
				'touch-target cursor-pointer hover:brightness-95 focus-visible:outline-2 focus-visible:outline-focus-ring',
			className
		)
	);
</script>

{#snippet contents()}
	{#if leading}
		<span class="inline-flex size-5 shrink-0 items-center justify-center">{@render leading()}</span>
	{:else if onremove}
		<span class="size-5 shrink-0" aria-hidden="true"></span>
	{/if}
	<span class="leading-none">{displayLabel}</span>
	{#if onremove}
		<button
			type="button"
			class="inline-flex size-5 shrink-0 items-center justify-center rounded-full text-current/70 transition-colors hover:bg-black/10 hover:text-current disabled:pointer-events-none disabled:opacity-40 dark:hover:bg-white/15"
			aria-label={removeLabel ?? `Remove ${displayLabel}`}
			{disabled}
			onclick={(event) => {
				event.stopPropagation();
				onremove?.();
			}}
		>
			<XIcon class="size-3.5" aria-hidden="true" />
		</button>
	{:else if leading}
		<span class="size-5 shrink-0" aria-hidden="true"></span>
	{/if}
{/snippet}

<AppTooltip text={tooltipText}>
	{#snippet trigger(attributes: HTMLAttributes<HTMLElement>)}
		{#if interactive}
			<button
				{...attributes}
				type="button"
				class={tagClass}
				style:background-color={appearance === 'filled' ? colors.backgroundColor : undefined}
				style:color={appearance === 'filled' ? colors.textColor : undefined}
				style:border-color={appearance === 'outlined' ? colors.backgroundColor : undefined}
				aria-pressed={pressed}
				aria-label={ariaLabel}
				{disabled}
				onclick={(event) => {
					attributes.onclick?.(event);
					onclick?.(event);
				}}
			>
				{@render contents()}
			</button>
		{:else}
			<span
				{...attributes}
				class={tagClass}
				style:background-color={appearance === 'filled' ? colors.backgroundColor : undefined}
				style:color={appearance === 'filled' ? colors.textColor : undefined}
				style:border-color={appearance === 'outlined' ? colors.backgroundColor : undefined}
			>
				{@render contents()}
			</span>
		{/if}
	{/snippet}
</AppTooltip>
