<script lang="ts">
	import FolderPlusIcon from '@lucide/svelte/icons/folder-plus';
	import HighlighterIcon from '@lucide/svelte/icons/highlighter';
	import MessageSquarePlusIcon from '@lucide/svelte/icons/message-square-plus';
	import PlusIcon from '@lucide/svelte/icons/plus';
	import { blur } from 'svelte/transition';
	import type { SvelteSet } from 'svelte/reactivity';
	import { m } from '$lib/paraglide/messages';
	import type { FileBlockView, ReviewState } from '$lib/review/review-state.svelte';
	import { btnPrimary, cn } from '$lib/utils/tailwind';
	import BlockList from './BlockList.svelte';
	import OrphanedComments from './OrphanedComments.svelte';
	import { DOCUMENT_TITLE_MAX_CHARS } from '$lib/documents/document-limits';

	let {
		review,
		titleElement = $bindable(null),
		collapsedIds,
		highlightKey,
		focusCommentId,
		commentsExternal,
		highlightedAnnotationId,
		onAnnotationActivate,
		onAddComment,
		onAddFiles,
		onRemoveFile,
		onRevealFile,
		onAddVersion
	}: {
		review: ReviewState;
		titleElement?: HTMLInputElement | null;
		collapsedIds: SvelteSet<string>;
		highlightKey: string | null;
		focusCommentId: string | null;
		commentsExternal: boolean;
		highlightedAnnotationId: string | null;
		onAnnotationActivate: (id: string) => void;
		onAddComment: (index: number) => void;
		onAddFiles: () => void;
		onRemoveFile: (view: FileBlockView) => void;
		onRevealFile: (blockId: string) => void;
		onAddVersion: (view: FileBlockView, exerciseId: number, submissionId: number) => void;
	} = $props();
</script>

<section
	class="document-pane flex min-h-full max-w-full min-w-0 flex-col space-y-4 overflow-x-clip px-4 py-4 pb-24 md:px-5 md:py-8 md:pb-24"
>
	<div class="min-w-0 space-y-1">
		<h2 class="sr-only">{review.title.trim() || m.students_untitled()}</h2>
		<label class="block min-w-0">
			<span class="sr-only">{m.grading_title_label()}</span>
			<input
				bind:this={titleElement}
				type="text"
				bind:value={review.title}
				maxlength={DOCUMENT_TITLE_MAX_CHARS}
				placeholder={m.students_untitled()}
				class="-mx-2 w-[calc(100%+1rem)] min-w-0 rounded-lg border border-transparent bg-transparent px-2 py-1 font-display text-xl font-semibold text-surface-950-50 outline-none placeholder:text-surface-800-200 hover:bg-surface-100-900 focus:border-focus-ring focus:bg-surface-50-950 focus:ring-2 focus:ring-focus-ring sm:text-2xl"
			/>
		</label>
		{#if review.blocks.length > 0}
			<p class="flex items-center gap-1.5 text-xs text-surface-700-300">
				<HighlighterIcon class="size-3.5 shrink-0" aria-hidden="true" />
				{m.grading_highlight_hint()}
			</p>
		{/if}
	</div>

	<OrphanedComments {review} />

	{#if review.blocks.length === 0}
		<div
			in:blur
			class="flex grow flex-col items-center justify-center gap-3 py-10 text-center text-sm text-surface-800-200"
		>
			<div
				class="rounded-full bg-primary-100 p-3 text-primary-700 dark:bg-primary-950 dark:text-primary-300"
			>
				<MessageSquarePlusIcon class="size-6" aria-hidden="true" />
			</div>
			<div class="space-y-1">
				<p class="text-base font-semibold text-surface-950-50">{m.composer_empty_title()}</p>
				<p class="max-w-md">{m.composer_empty_body()}</p>
			</div>
			<div class="mt-2 flex flex-wrap items-center justify-center gap-2">
				<button type="button" onclick={onAddFiles} class={cn(btnPrimary, 'btn-sm')}>
					<FolderPlusIcon class="size-4" aria-hidden="true" />
					{m.composer_add_files()}
				</button>
				<button type="button" onclick={() => onAddComment(0)} class="btn preset-tonal btn-sm">
					<PlusIcon class="size-4" aria-hidden="true" />
					{m.review_add_comment_block()}
				</button>
			</div>
		</div>
	{:else}
		<BlockList
			{review}
			{collapsedIds}
			{highlightKey}
			{focusCommentId}
			{commentsExternal}
			{highlightedAnnotationId}
			{onAnnotationActivate}
			{onAddComment}
			{onRemoveFile}
			{onRevealFile}
			{onAddVersion}
		/>

		<div class="flex flex-wrap items-center justify-center gap-2">
			<button
				type="button"
				onclick={() => onAddComment(review.blocks.length)}
				class="btn preset-outlined-surface-300-700 btn-sm"
			>
				<PlusIcon class="size-4" aria-hidden="true" />
				{m.review_add_comment_block()}
			</button>
			<button type="button" onclick={onAddFiles} class="btn preset-outlined-surface-300-700 btn-sm">
				<FolderPlusIcon class="size-4" aria-hidden="true" />
				{m.composer_add_files()}
			</button>
		</div>
	{/if}
</section>

<style>
	.document-pane {
		-webkit-user-select: none;
		user-select: none;
	}

	.document-pane :global(.code-block),
	.document-pane :global(.tiptap),
	.document-pane :global(input),
	.document-pane :global(textarea) {
		-webkit-user-select: text;
		user-select: text;
	}
</style>
