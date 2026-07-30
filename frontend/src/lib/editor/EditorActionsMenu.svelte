<script lang="ts">
	import CheckIcon from '@lucide/svelte/icons/check';
	import EllipsisVerticalIcon from '@lucide/svelte/icons/ellipsis-vertical';
	import LinkIcon from '@lucide/svelte/icons/link';
	import MoveIcon from '@lucide/svelte/icons/move';
	import TrashIcon from '@lucide/svelte/icons/trash';
	import AppMenu from '$lib/components/AppMenu.svelte';
	import AppMenuItem from '$lib/components/AppMenuItem.svelte';
	import { m } from '$lib/paraglide/messages';
	import type { Snippet } from 'svelte';
	import { cn } from '$lib/utils/tailwind';
	import { editorToolbarButtonClass } from './editor-toolbar';

	type Props = {
		open: boolean;
		triggerElement: HTMLButtonElement | null;
		staffOnly: boolean;
		allowStaffOnly: boolean;
		onToggleStaffOnly: () => void;
		onCopyLink?: () => void | Promise<void>;
		onMove?: () => void;
		onDelete: () => void;
		formatActions?: Snippet;
		class?: string;
	};

	let {
		open = $bindable(),
		triggerElement = $bindable(),
		staffOnly,
		allowStaffOnly,
		onToggleStaffOnly,
		onCopyLink,
		onMove,
		onDelete,
		formatActions,
		class: className
	}: Props = $props();
</script>

<div class={cn('shrink-0', className)}>
	<AppMenu
		bind:open
		bind:triggerElement
		triggerTitle={m.editor_comment_actions()}
		triggerClass={editorToolbarButtonClass}
		positioning={{ placement: 'bottom-end' }}
		contentClass="w-56"
	>
		{#snippet trigger()}
			<EllipsisVerticalIcon class="size-4" aria-hidden="true" />
		{/snippet}
		{#if formatActions}
			{@render formatActions()}
			<hr class="my-1 border-surface-300-700" />
		{/if}
		{#if onCopyLink}
			<AppMenuItem onclick={() => void onCopyLink()} class="flex items-center gap-2">
				<LinkIcon class="size-4 shrink-0" aria-hidden="true" />
				{m.review_copy_link()}
			</AppMenuItem>
		{/if}
		{#if allowStaffOnly}
			<AppMenuItem onclick={onToggleStaffOnly} class="flex items-center gap-2">
				<span class="flex size-4 shrink-0 items-center justify-center">
					{#if !staffOnly}<CheckIcon class="size-4" aria-hidden="true" />{/if}
				</span>
				{m.editor_visible_to_student()}
			</AppMenuItem>
		{/if}
		{#if onMove}
			<AppMenuItem onclick={onMove} class="flex items-center gap-2">
				<MoveIcon class="size-4 shrink-0" aria-hidden="true" />
				{m.editor_move_comment()}
			</AppMenuItem>
		{/if}
		<hr class="my-1 border-surface-300-700" />
		<AppMenuItem danger onclick={onDelete} class="flex items-center gap-2">
			<TrashIcon class="size-4 shrink-0" aria-hidden="true" />
			{m.editor_remove_comment()}
		</AppMenuItem>
	</AppMenu>
</div>
