<script lang="ts">
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import type { Snippet } from 'svelte';
	import AppDialog from '$lib/components/AppDialog.svelte';
	import { btnPrimary, cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';

	let {
		title,
		description,
		confirmLabel,
		cancelLabel = m.common_cancel(),
		danger = false,
		busy = false,
		returnFocus,
		onconfirm,
		onclose,
		children
	}: {
		title: string;
		description?: string;
		confirmLabel: string;
		cancelLabel?: string;
		danger?: boolean;
		busy?: boolean;
		returnFocus?: HTMLElement | null;
		onconfirm: () => void;
		onclose: () => void;
		children?: Snippet;
	} = $props();
</script>

<AppDialog
	{title}
	{description}
	{returnFocus}
	closeOnEscape={!busy}
	closeOnInteractOutside={!busy}
	onDefaultAction={onconfirm}
	defaultActionDisabled={busy}
	onclose={() => {
		if (!busy) onclose();
	}}
	bodyClass={children ? 'space-y-3 p-5' : 'hidden'}
	footerClass="flex justify-end gap-2"
>
	{@render children?.()}
	{#snippet footer()}
		<button type="button" class="btn preset-tonal" disabled={busy} onclick={onclose}>
			{cancelLabel}
		</button>
		<button
			type="button"
			class={cn(danger ? 'btn preset-tonal-error' : btnPrimary)}
			disabled={busy}
			onclick={onconfirm}
		>
			{#if busy}<LoaderIcon class="size-4 animate-spin" />{/if}
			{confirmLabel}
		</button>
	{/snippet}
</AppDialog>
