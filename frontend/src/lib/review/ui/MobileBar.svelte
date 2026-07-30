<script lang="ts">
	import CommentBadge from '$lib/annotations/CommentBadge.svelte';
	import FolderIcon from '@lucide/svelte/icons/folder';
	import MailIcon from '@lucide/svelte/icons/mail';
	import PlusIcon from '@lucide/svelte/icons/plus';
	import Redo2Icon from '@lucide/svelte/icons/redo-2';
	import Undo2Icon from '@lucide/svelte/icons/undo-2';
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import {
		mobileBarContainer,
		mobileBarGrowPill,
		mobileBarPrimaryColor,
		mobileBarRow
	} from '$lib/review/mobile-bar';
	import { cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';

	// Hidden while an editor has focus so it does not cover the software keyboard.
	let {
		review,
		hidden,
		onFiles,
		onAddComment,
		onEmail,
		onUndo,
		onRedo
	}: {
		review: ReviewState;
		hidden: boolean;
		onFiles: () => void;
		onAddComment: () => void;
		onEmail: () => void;
		/** Global undo/redo; touch devices have no Cmd+Z. */
		onUndo: () => void;
		onRedo: () => void;
	} = $props();
</script>

{#snippet iconButton(
	Icon: typeof Undo2Icon,
	label: string,
	onclick: () => void,
	opts: { disabled?: boolean; primary?: boolean }
)}
	<button
		type="button"
		{onclick}
		disabled={opts.disabled}
		aria-label={label}
		title={label}
		class={cn(
			'flex size-11 shrink-0 items-center justify-center rounded-full disabled:opacity-40',
			opts.primary ? mobileBarPrimaryColor : 'bg-surface-200-800 text-surface-900-100'
		)}
	>
		<Icon class="size-5" aria-hidden="true" />
	</button>
{/snippet}

<nav aria-label={m.composer_mobile_actions()} class={cn(mobileBarContainer, hidden && 'hidden')}>
	<div class={mobileBarRow}>
		<button
			type="button"
			onclick={onFiles}
			aria-label={m.composer_files_summary({
				files: review.fileBlockCount,
				comments: review.totalCommentCount
			})}
			class={mobileBarGrowPill}
		>
			<FolderIcon class="size-4 shrink-0" aria-hidden="true" />
			{m.composer_files_button()}
			<span class="font-mono text-xs text-surface-800-200">
				{review.fileBlockCount}
			</span>
			{#if review.totalCommentCount > 0}
				<CommentBadge count={review.totalCommentCount} />
			{/if}
		</button>
		{@render iconButton(Undo2Icon, m.review_undo(), onUndo, { disabled: !review.history.canUndo })}
		{@render iconButton(Redo2Icon, m.review_redo(), onRedo, { disabled: !review.history.canRedo })}
		{@render iconButton(PlusIcon, m.review_add_comment_block(), onAddComment, {})}
		{@render iconButton(MailIcon, m.email_preview_button(), onEmail, { primary: true })}
	</div>
</nav>
