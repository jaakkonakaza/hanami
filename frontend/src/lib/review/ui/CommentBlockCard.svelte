<script lang="ts">
	import LazyEditor from '$lib/editor/LazyEditor.svelte';
	import AppTooltip from '$lib/components/AppTooltip.svelte';
	import CommentBlockLabel from '$lib/annotations/CommentBlockLabel.svelte';
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import type { CommentBlock } from '$lib/documents/schema';
	import type { Editor as TiptapEditor } from '@tiptap/core';
	import ArrowDownIcon from '@lucide/svelte/icons/arrow-down';
	import ArrowUpIcon from '@lucide/svelte/icons/arrow-up';
	import EyeOffIcon from '@lucide/svelte/icons/eye-off';
	import GripVerticalIcon from '@lucide/svelte/icons/grip-vertical';
	import { cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';
	import { getToastState } from '$lib/stores/toast.svelte';

	let {
		review,
		block,
		focusOnMount = false,
		canMoveUp,
		canMoveDown,
		onMoveUp,
		onMoveDown,
		onNavigateUp,
		onNavigateDown
	}: {
		review: ReviewState;
		block: CommentBlock;
		focusOnMount?: boolean;
		canMoveUp: boolean;
		canMoveDown: boolean;
		onMoveUp: () => void;
		onMoveDown: () => void;
		onNavigateUp?: () => void;
		onNavigateDown?: () => void;
	} = $props();
	const toast = getToastState();

	let getEditor = $state<(() => TiptapEditor | null) | null>(null);
	let editorCard = $state<HTMLElement | null>(null);
	let focused = false;

	$effect(() => {
		if (!focusOnMount || focused) return;
		const editor = getEditor?.();
		if (editor) {
			focused = true;
			focusEditor('end');
		}
	});

	const editable = {
		get id() {
			return block.id;
		},
		get content() {
			return block.content;
		},
		get staffOnly() {
			return block.staffOnly;
		}
	};

	async function copyLink() {
		await navigator.clipboard.writeText(`${location.origin}${location.pathname}#c-${block.id}`);
		toast.success(m.review_link_copied());
	}

	function onHandleKeydown(event: KeyboardEvent) {
		if (!event.altKey) return;
		if (event.key === 'ArrowUp') {
			event.preventDefault();
			onMoveUp();
		} else if (event.key === 'ArrowDown') {
			event.preventDefault();
			onMoveDown();
		}
	}

	export function focusEditor(position: 'start' | 'end') {
		const markdown = editorCard?.querySelector<HTMLTextAreaElement>('textarea');
		if (markdown) {
			markdown.focus({ preventScroll: true });
			const offset = position === 'start' ? 0 : markdown.value.length;
			markdown.setSelectionRange(offset, offset);
			return;
		}
		const editor = getEditor?.();
		if (!editor) return;
		editor.commands.focus(position);
	}

	function onEditorKeydown(event: KeyboardEvent) {
		if (event.defaultPrevented) return;
		if (event.key !== 'ArrowUp' && event.key !== 'ArrowDown') return;
		if (event.altKey || event.metaKey || event.ctrlKey || event.shiftKey) return;
		const target = event.target as HTMLElement;
		const down = event.key === 'ArrowDown';

		if (target instanceof HTMLTextAreaElement) {
			if (target.selectionStart !== target.selectionEnd) return;
			if (down ? target.selectionEnd !== target.value.length : target.selectionStart !== 0) return;
		} else {
			if (!target.closest('[id^="annotation-editor-"]')) return;
			const editor = getEditor?.();
			if (!editor || !editor.state.selection.empty) return;
			const head = editor.state.selection.$head;
			const atBoundaryBlock = down
				? head.index(0) === editor.state.doc.childCount - 1
				: head.index(0) === 0;
			if (!atBoundaryBlock || !editor.view.endOfTextblock(down ? 'down' : 'up')) return;
		}

		event.preventDefault();
		if (down) onNavigateDown?.();
		else onNavigateUp?.();
	}

	function editorKeyboardNavigation(node: HTMLElement) {
		node.addEventListener('keydown', onEditorKeydown);
		return {
			destroy: () => node.removeEventListener('keydown', onEditorKeydown)
		};
	}
</script>

<section
	id={`c-${block.id}`}
	class={cn(
		'rounded-lg',
		block.staffOnly && 'border border-dashed border-warning-500 p-1 dark:border-warning-600'
	)}
	title={block.staffOnly ? m.review_comment_block_staff_only() : undefined}
>
	<div class="mb-1 flex items-center gap-1.5 px-1">
		<button
			type="button"
			data-drag-handle
			aria-label={m.composer_drag_reorder()}
			title={m.composer_drag_reorder()}
			class="shrink-0 cursor-grab touch-none rounded p-1 text-surface-800-200 hover:preset-tonal active:cursor-grabbing"
			onkeydown={onHandleKeydown}
		>
			<GripVerticalIcon class="size-4" aria-hidden="true" />
		</button>
		<CommentBlockLabel>
			{#snippet trailing()}
				{#if block.staffOnly}
					<EyeOffIcon class="size-3.5 text-warning-950 dark:text-warning-300" aria-hidden="true" />
					<span class="text-warning-950 dark:text-warning-300">
						{m.review_comment_block_staff_only()}
					</span>
				{/if}
			{/snippet}
		</CommentBlockLabel>
		<div class="grow"></div>
		<AppTooltip text={m.review_move_block_up()}>
			{#snippet trigger(attributes)}
				<button
					{...attributes}
					type="button"
					aria-label={m.review_move_block_up()}
					disabled={!canMoveUp}
					onclick={onMoveUp}
					class="rounded p-1 text-surface-800-200 hover:preset-tonal disabled:opacity-40"
				>
					<ArrowUpIcon class="size-3.5" aria-hidden="true" />
				</button>
			{/snippet}
		</AppTooltip>
		<AppTooltip text={m.review_move_block_down()}>
			{#snippet trigger(attributes)}
				<button
					{...attributes}
					type="button"
					aria-label={m.review_move_block_down()}
					disabled={!canMoveDown}
					onclick={onMoveDown}
					class="rounded p-1 text-surface-800-200 hover:preset-tonal disabled:opacity-40"
				>
					<ArrowDownIcon class="size-3.5" aria-hidden="true" />
				</button>
			{/snippet}
		</AppTooltip>
	</div>
	<div
		bind:this={editorCard}
		use:editorKeyboardNavigation
		class="overflow-hidden rounded border border-surface-300-700 bg-surface-50-950 font-sans whitespace-normal text-surface-950-50 shadow-md shadow-black/10"
	>
		<LazyEditor
			annotation={editable}
			registerEditor={(editor) => {
				getEditor = editor;
			}}
			deleteComment={() => review.removeCommentBlock(block.id)}
			allowStaffOnly
			onContentChange={(content) => review.updateCommentBlock(block.id, content)}
			onStaffOnlyChange={(staffOnly) => review.setCommentBlockStaffOnly(block.id, staffOnly)}
			onCopyLink={review.documentId !== null ? copyLink : undefined}
		/>
	</div>
</section>
