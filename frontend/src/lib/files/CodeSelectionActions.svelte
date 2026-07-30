<script lang="ts">
	import CheckIcon from '@lucide/svelte/icons/check';
	import MessageSquarePlusIcon from '@lucide/svelte/icons/message-square-plus';
	import TextQuoteIcon from '@lucide/svelte/icons/text-quote';
	import XIcon from '@lucide/svelte/icons/x';
	import { Portal } from '@skeletonlabs/skeleton-svelte';
	import Kbd from '$lib/components/Kbd.svelte';
	import { m } from '$lib/paraglide/messages';
	import { shortcuts } from '$lib/utils/keyboard-shortcuts';
	import { cn } from '$lib/utils/tailwind';

	type Props = {
		moving: boolean;
		hasSelection: boolean;
		onCreate: () => void;
		onConfirmMove: () => void;
		onCancel: () => void;
		onSelectPhrase?: () => void;
	};

	let { moving, hasSelection, onCreate, onConfirmMove, onCancel, onSelectPhrase }: Props = $props();
	const position =
		'fixed inset-x-3 bottom-[calc(env(safe-area-inset-bottom)+4.75rem)] z-50 mx-auto w-fit max-w-[calc(100vw-1.5rem)] md:bottom-[calc(env(safe-area-inset-bottom)+0.75rem)]';
	const button = 'btn gap-2 rounded-full px-3';
	const shortcut =
		'ml-1 shrink-0 rounded-full bg-surface-950/10 px-1.5 py-1 text-[10px] text-inherit dark:bg-surface-50/10';
</script>

<Portal>
	{#if moving || onSelectPhrase}
		<div
			data-selection-actions
			class={cn(
				position,
				'flex items-center gap-2 rounded-full border border-surface-300-700 bg-surface-50-950 p-2 shadow-xl shadow-surface-950/20'
			)}
		>
			{#if moving}
				<span class="hidden pl-2 text-sm text-surface-600-400 sm:inline">
					{m.code_move_prompt()}
				</span>
				<button
					type="button"
					disabled={!hasSelection}
					onclick={onConfirmMove}
					class={cn(button, 'preset-filled-primary-500 disabled:opacity-50')}
				>
					<CheckIcon class="size-4 shrink-0" aria-hidden="true" />
					<span class="sm:hidden">{m.common_confirm()}</span>
					<span class="hidden sm:inline">{m.code_confirm_move()}</span>
					<Kbd shortcut={shortcuts.confirm} class={shortcut} />
				</button>
				<button type="button" onclick={onCancel} class={cn(button, 'preset-tonal')}>
					<XIcon class="size-4 shrink-0" aria-hidden="true" />
					<span>{m.common_cancel()}</span>
					<Kbd shortcut={shortcuts.cancel} class={shortcut} />
				</button>
			{:else if onSelectPhrase}
				<button type="button" onclick={onCreate} class={cn(button, 'preset-tonal')}>
					<MessageSquarePlusIcon class="size-4 shrink-0" aria-hidden="true" />
					<span>{m.code_empty_comment()}</span>
					<Kbd shortcut={shortcuts.confirm} class={shortcut} />
				</button>
				<button
					type="button"
					onclick={onSelectPhrase}
					class={cn(button, 'preset-filled-primary-500')}
				>
					<TextQuoteIcon class="size-4 shrink-0" aria-hidden="true" />
					<span>{m.code_select_phrase()}</span>
					<Kbd shortcut={shortcuts.selectPhrase} class={shortcut} />
				</button>
			{/if}
		</div>
	{:else}
		<button
			data-selection-actions
			type="button"
			onclick={onCreate}
			class={cn(
				position,
				button,
				'border border-primary-600 preset-filled-primary-500 px-4 shadow-xl shadow-surface-950/20'
			)}
		>
			<MessageSquarePlusIcon class="size-4 shrink-0" aria-hidden="true" />
			<span>{m.code_add_annotation()}</span>
			<Kbd shortcut={shortcuts.confirm} class={shortcut} />
		</button>
	{/if}
</Portal>
