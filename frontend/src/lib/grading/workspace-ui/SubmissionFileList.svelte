<script lang="ts">
	import { Switch } from '@skeletonlabs/skeleton-svelte';
	import FileTree from '$lib/files/FileTree.svelte';
	import WorkspacePanelHeader from '$lib/workspace/WorkspacePanelHeader.svelte';
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import { m } from '$lib/paraglide/messages';
	import { SvelteSet } from 'svelte/reactivity';
	import { buildGradingFileTree, orderGradingFileViews } from './grading-file-order';

	let {
		review,
		activeCategoryId,
		onFileActivate,
		activeFileKey
	}: {
		review: ReviewState;
		activeCategoryId: string | null;
		onFileActivate: (key: string) => void;
		activeFileKey?: string;
	} = $props();

	const views = $derived(orderGradingFileViews(review.visibleOpenFileViews));

	const fileIds = $derived(new Set(views.map((view) => view.key)));
	const expandedIds = new SvelteSet<string>();

	const fileTree = $derived(buildGradingFileTree(views.map((view) => view.key)));

	type OpenState = 'closed' | 'loading' | 'open' | 'partial';
	const openStates = $derived(
		new Map<string, OpenState>(
			views.map((view) => [view.key, view.state === 'loading' ? 'loading' : 'open'])
		)
	);

	const commentCounts = $derived(
		new Map(
			views
				.map((view): [string, number] => [
					view.key,
					review.categoryAnnotationCount(view.key, activeCategoryId)
				])
				.filter(([, count]) => count > 0)
		)
	);
</script>

<div class="pb-1">
	<WorkspacePanelHeader title={m.pages_files_title()} class="px-4 pt-2" />
	{#if review.templateMatchCount > 0 || review.hideTemplateFiles}
		<Switch
			checked={review.hideTemplateFiles}
			onCheckedChange={(details) => (review.hideTemplateFiles = details.checked)}
			class="w-full cursor-pointer px-4 py-1.5 text-surface-800-200"
		>
			<Switch.Label class="min-w-0 flex-1 text-xs leading-tight font-normal">
				{m.grading_hide_template_files()}
			</Switch.Label>
			<Switch.Control class="shrink-0"><Switch.Thumb /></Switch.Control>
			<Switch.HiddenInput />
		</Switch>
		{#if review.hiddenTemplateFileCount > 0}
			<p class="px-4 pb-1 text-xs text-surface-500">
				{m.grading_hidden_template_files({ count: review.hiddenTemplateFileCount })}
			</p>
		{/if}
	{/if}
	{#if views.length === 0}
		<p class="px-4 pb-1 text-xs text-surface-500">{m.pages_no_files()}</p>
	{:else}
		<FileTree
			{fileTree}
			{expandedIds}
			{openStates}
			{commentCounts}
			activeId={activeFileKey}
			onExpandedChange={(_, next) => {
				expandedIds.clear();
				for (const id of next) expandedIds.add(id);
			}}
			onItemSelected={(id) => {
				if (fileIds.has(id)) onFileActivate(id);
				else if (expandedIds.has(id)) expandedIds.delete(id);
				else expandedIds.add(id);
			}}
		/>
	{/if}
</div>
