<script lang="ts">
	import FileIcon from '@lucide/svelte/icons/file';
	import SearchPaletteDialog from '$lib/components/SearchPaletteDialog.svelte';
	import CommentBadge from '$lib/annotations/CommentBadge.svelte';
	import CheckCircle2Icon from '@lucide/svelte/icons/check-circle-2';
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import type { FileLocator } from '$lib/submissions/model/file-ref';
	import type { FileTreeItem } from '$lib/submissions/model/file-tree';
	import { cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';

	let {
		review,
		query = $bindable(''),
		onActivate,
		onclose
	}: {
		review: ReviewState;
		query?: string;
		onActivate: (target: string | FileLocator) => void;
		onclose: () => void;
	} = $props();

	let palette = $state<ReturnType<typeof SearchPaletteDialog>>();

	type Entry = { id: string; locator?: FileLocator; filename: string; path: string };

	const entries = $derived.by((): Entry[] => {
		const found: Entry[] = [];
		const walk = (items: FileTreeItem[], crumbs: string[]) => {
			for (const item of items) {
				if (item.disabled) continue;
				if (item.children) {
					walk(item.children, [...crumbs, item.title]);
				} else {
					found.push({
						id: item.id,
						locator: item.locator,
						filename: item.title,
						path: crumbs.join(' / ')
					});
				}
			}
		};
		walk(review.tree, []);
		return found;
	});

	const matches = $derived.by(() => {
		const needle = query.trim().toLowerCase();
		if (needle === '') return entries;
		return entries.filter((entry) =>
			`${entry.filename} ${entry.path}`.toLowerCase().includes(needle)
		);
	});

	$effect(() => {
		void matches;
		palette?.reset();
	});

	function activate(entry: Entry) {
		onclose();
		onActivate(entry.locator ?? entry.id);
	}
</script>

<SearchPaletteDialog
	bind:this={palette}
	title={m.composer_quick_open_placeholder()}
	placeholder={m.composer_quick_open_placeholder()}
	bind:query
	items={matches}
	key={(entry) => entry.id}
	optionIdPrefix="file-quick-open-option"
	onSelect={(index) => activate(matches[index])}
	{onclose}
>
	{#snippet row(entry, index, ctx)}
		{@const state = review.openStates.get(entry.id)}
		{@const commentCount =
			review.commentCounts.get(entry.id) ?? review.assignmentCommentCounts.get(entry.id) ?? 0}
		<button
			type="button"
			{...ctx.optionAttrs(index)}
			onclick={() => activate(entry)}
			onpointerenter={() => ctx.setActive(index)}
			class={cn(
				'flex w-full items-center gap-3 rounded-xl p-2.5 text-left',
				index === ctx.activeIndex && 'bg-surface-200-800'
			)}
		>
			<FileIcon class="size-4 shrink-0 text-surface-600" aria-hidden="true" />
			<span class="min-w-0 flex-1">
				<span class="block truncate font-medium dark:text-surface-100">
					{entry.filename}
				</span>
				<span class="block truncate text-xs text-surface-800-200">
					{entry.path}
				</span>
			</span>
			{#if commentCount > 0}
				<CommentBadge count={commentCount} />
			{/if}
			{#if state === 'open' || state === 'loading'}
				<CheckCircle2Icon
					class="size-4 shrink-0 text-primary-800 dark:text-primary-300"
					aria-label={m.composer_in_document()}
				/>
			{/if}
		</button>
	{/snippet}
	{#snippet emptyState()}
		<div class="p-4 text-center text-sm text-surface-700" role="status">
			{m.composer_quick_open_empty()}
		</div>
	{/snippet}
</SearchPaletteDialog>
