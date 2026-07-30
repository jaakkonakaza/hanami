<script lang="ts">
	import FileTree from '$lib/files/FileTree.svelte';
	import TreeSkeleton from '$lib/files/TreeSkeleton.svelte';
	import TreeSettings from './TreeSettings.svelte';
	import DocumentOutline from './DocumentOutline.svelte';
	import { SegmentedControl } from '@skeletonlabs/skeleton-svelte';
	import {
		segmentedControlClass,
		segmentedIndicatorClass,
		segmentedItemClass,
		segmentedItemTextClass
	} from '$lib/components/segmented-control';
	import FileTextIcon from '@lucide/svelte/icons/file-text';
	import FolderTreeIcon from '@lucide/svelte/icons/folder-tree';
	import { formatFullDateTime } from '$lib/utils/date';
	import AppMenu from '$lib/components/AppMenu.svelte';
	import AppMenuItem from '$lib/components/AppMenuItem.svelte';
	import { tick, untrack } from 'svelte';
	import type { PersistedState } from '$lib/stores/persisted.svelte';
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import { cn } from '$lib/utils/tailwind';
	import { assignmentFileNodeId } from '$lib/submissions/model/file-tree-ids';
	import type { FileTreeItem } from '$lib/submissions/model/file-tree';
	import {
		collectFolderIds,
		filterTree,
		sortTree,
		type TreeFilePredicate
	} from '$lib/utils/tree-view';
	import { fileBaseId, fileKey, pin, type FileLocator } from '$lib/submissions/model/file-ref';
	import {
		countOpenDescendants,
		isTreeFileOpen,
		withHiddenOpenCounts
	} from '$lib/review/tree-open-counts';
	import { m } from '$lib/paraglide/messages';
	import type { TreeSettings as TreeSettingsValues } from './tree-settings';
	import { findTreeItem } from '$lib/review/review-projections';
	import {
		blockIdsWithinTreeItem,
		filterFileTreeByTitle,
		treeAncestorIds,
		withSubmissionVersionNodes,
		type SubmissionVersion
	} from '$lib/review/library-tree';

	let {
		review,
		filterState,
		settings,
		activeBlockId = null,
		activeFileBlockId = null,
		treeRevealRequest = { blockId: null, token: 0 },
		onFileActivated,
		onVersionActivated,
		onRemoveFile,
		onRemoveBlocks,
		onCloseEmptyBlocks,
		onCloseEmptyFiles,
		onActivateTitle,
		onActivateBlock,
		onActivateAnnotation
	}: {
		review: ReviewState;
		filterState: { text: string };
		settings: PersistedState<TreeSettingsValues>;
		/** "You are here" signals from the reading surface (focus first, else
		 *  scroll-spy): any block for the outline, file blocks for the tree. */
		activeBlockId?: string | null;
		activeFileBlockId?: string | null;
		treeRevealRequest?: { blockId: string | null; token: number };
		onFileActivated: (target: string | FileLocator) => void;
		onVersionActivated: (base: FileLocator, exerciseId: number, submissionId: number) => void;
		onRemoveFile: (target: string | FileLocator) => void;
		onRemoveBlocks: (blockIds: string[]) => void;
		onCloseEmptyBlocks: (blockIds: string[]) => void;
		onCloseEmptyFiles: () => void;
		onActivateTitle: () => void;
		onActivateBlock: (blockId: string) => void;
		onActivateAnnotation: (blockId: string, annotationId: string) => void;
	} = $props();

	// The tree selection callback does not include pointer modifiers.
	let lastAltClick = false;

	const needle = $derived(filterState.text.trim().toLowerCase());

	// Comment counts for the current view: assignment-view node ids carry an
	// @e<exerciseId> suffix, served by the store's additive second map.
	const commentCounts = $derived(
		settings.value.view === 'assignment'
			? new Map([...review.commentCounts, ...review.assignmentCommentCounts])
			: review.commentCounts
	);

	const filterPredicates = $derived.by(() => {
		const predicates: TreeFilePredicate[] = [];
		const current = settings.value;
		if (current.hideNoSubmissions) {
			// Until the per-student snapshot streams in, versionCount is 0 for
			// every file; only filter once the item knows its submissions.
			predicates.push((item) => !item.pointsLoaded || (item.versionCount ?? 0) > 0);
		}
		if (current.onlyCommented) {
			predicates.push((item) => (commentCounts.get(item.id) ?? 0) > 0);
		}
		if (current.onlyInDocument) {
			predicates.push((item) => {
				const state = review.openStates.get(item.id);
				return state === 'open' || state === 'loading';
			});
		}
		return predicates;
	});

	const processedTree = $derived(
		sortTree(filterTree(review.tree, filterPredicates), settings.value.sort)
	);
	const visibleTree = $derived(
		needle === '' ? processedTree : filterFileTreeByTitle(processedTree, needle)
	);

	function openVersionKeys(base: FileLocator): Set<string> {
		const baseId = fileBaseId(base);
		// eslint-disable-next-line svelte/prefer-svelte-reactivity -- transient local set, not reactive state
		const keys = new Set<string>();
		for (const view of review.fileBlockViews) {
			if (fileBaseId(view.block.ref) === baseId) keys.add(view.key);
		}
		return keys;
	}

	const treeWithVersions = $derived(
		withSubmissionVersionNodes(visibleTree, versionItems, openVersionKeys)
	);

	const filterExpandedIds = $derived(
		needle === '' ? new Set<string>() : new Set(collectFolderIds(visibleTree))
	);

	const effectiveExpanded = $derived(needle === '' ? review.expandedIds : filterExpandedIds);

	function totalComments(item: FileTreeItem): number {
		const aggregate = commentCounts.get(item.id);
		if (aggregate !== undefined) return aggregate;
		if (item.kind === 'version') return review.annotationCount(item.id);
		return item.children?.reduce((total, child) => total + totalComments(child), 0) ?? 0;
	}

	const revealedCommentCounts = $derived.by(() => {
		// eslint-disable-next-line svelte/prefer-svelte-reactivity -- derived output, rebuilt per recompute
		const counts = new Map<string, number>();
		const visit = (items: FileTreeItem[]) => {
			for (const item of items) {
				const hasChildren = (item.children?.length ?? 0) > 0;
				const count = totalComments(item);
				if (count > 0 && (!hasChildren || !effectiveExpanded.has(item.id))) {
					counts.set(item.id, count);
				}
				if (hasChildren) visit(item.children!);
			}
		};
		visit(treeWithVersions);
		return counts;
	});

	const emptyFileCount = $derived(
		review.fileBlockViews.filter((view) => review.annotationCount(view.key) === 0).length
	);

	const treeWithCounts = $derived(
		withHiddenOpenCounts(treeWithVersions, effectiveExpanded, review.openStates)
	);

	function revealNode(item: FileTreeItem) {
		for (const id of [item.id, ...collectFolderIds(item.children ?? [])]) {
			review.expandedIds.add(id);
		}
	}
	function openBlockIdsUnder(item: FileTreeItem): string[] {
		return blockIdsWithinTreeItem(item, review.fileBlockViews);
	}
	function closeNode(item: FileTreeItem) {
		onRemoveBlocks(openBlockIdsUnder(item));
	}
	function closeNodeEmpty(item: FileTreeItem) {
		onCloseEmptyBlocks(openBlockIdsUnder(item));
	}
	function activateOpenCount(item: FileTreeItem) {
		const blockIds = openBlockIdsUnder(item);
		if (blockIds.length === 1) onRemoveBlocks(blockIds);
		else revealNode(item);
	}

	let contextItem = $state<FileTreeItem | null>(null);
	let contextPos = $state({ x: 0, y: 0 });
	let contextOpen = $state(false);
	const contextIsFolder = $derived(
		!!contextItem && !contextItem.locator && contextItem.kind !== 'file'
	);
	const contextHasOpen = $derived.by(() => {
		if (!contextItem) return false;
		return contextIsFolder
			? countOpenDescendants(contextItem, review.openStates) > 0
			: isTreeFileOpen(contextItem, review.openStates);
	});

	function openContextMenu(nodeId: string, event: MouseEvent) {
		const item = findTreeItem(treeWithCounts, nodeId);
		if (!item || item.kind === 'version' || item.kind === 'group') return;
		event.preventDefault();
		contextItem = item;
		contextPos = { x: event.clientX, y: event.clientY };
		contextOpen = true;
	}

	function expandAll() {
		for (const id of collectFolderIds(visibleTree)) review.expandedIds.add(id);
	}

	function collapseAll() {
		review.expandedIds.clear();
	}

	const activationTarget = (item: FileTreeItem): string | FileLocator => item.locator ?? item.id;

	const activeTreeId = $derived(
		activeFileBlockId === null ? undefined : treeIdForBlock(activeFileBlockId, true)
	);

	function treeIdForBlock(blockId: string, revealSubmission = false): string | undefined {
		const block = review.blocks.find(
			(candidate) => candidate.id === blockId && candidate.type === 'file'
		);
		if (!block || block.type !== 'file') return undefined;
		const ref = block.ref;
		if (revealSubmission && openVersionKeys(ref).size > 1) return fileKey(ref);
		if (settings.value.view !== 'assignment') return fileBaseId(ref);
		return assignmentFileNodeId(ref.weekId, ref.module, ref.filename, ref.exerciseId);
	}

	let treeScrollEl = $state<HTMLElement | null>(null);
	let revealedActiveFileBlockId: string | null = null;

	$effect(() => {
		const { blockId, token } = treeRevealRequest;
		if (blockId === null || token === 0) return;
		void (async () => {
			settings.value.pane = 'files';
			await tick();
			const id = treeIdForBlock(blockId, true);
			if (!id) return;
			const path = treeAncestorIds(treeWithCounts, id);
			if (!path) return;
			for (const folderId of path) review.expandedIds.add(folderId);
			await tick();
			const row = treeScrollEl?.querySelector<HTMLElement>(`[data-tree-node="${CSS.escape(id)}"]`);
			if (row && treeScrollEl) {
				const rowRect = row.getBoundingClientRect();
				const paneRect = treeScrollEl.getBoundingClientRect();
				treeScrollEl.scrollTop +=
					rowRect.top - paneRect.top - (paneRect.height - rowRect.height) / 2;
			}
			row?.closest<HTMLElement>('[role="treeitem"]')?.focus();
		})();
	});

	$effect(() => {
		const blockId = activeFileBlockId;
		if (blockId === revealedActiveFileBlockId) return;
		revealedActiveFileBlockId = blockId;
		if (blockId === null) return;
		untrack(() => {
			const block = review.blocks.find(
				(candidate) => candidate.id === blockId && candidate.type === 'file'
			);
			if (!block || block.type !== 'file' || openVersionKeys(block.ref).size < 2) return;
			const id = treeIdForBlock(blockId, true);
			if (!id) return;
			const path = treeAncestorIds(treeWithCounts, id);
			if (!path) return;
			for (const ancestorId of path) review.expandedIds.add(ancestorId);
		});
	});

	$effect(() => {
		const id = activeTreeId;
		if (id === undefined || !treeScrollEl) return;
		untrack(() => {
			const path = treeAncestorIds(visibleTree, id);
			if (!path) return;
			const expanded = needle !== '' ? filterExpandedIds : review.expandedIds;
			if (!path.every((folderId) => expanded.has(folderId))) return;
			const row = treeScrollEl!.querySelector<HTMLElement>(`[data-tree-node="${CSS.escape(id)}"]`);
			if (!row) return;
			const rect = row.getBoundingClientRect();
			const paneRect = treeScrollEl!.getBoundingClientRect();
			if (rect.top < paneRect.top) treeScrollEl!.scrollTop += rect.top - paneRect.top;
			else if (rect.bottom > paneRect.bottom) {
				treeScrollEl!.scrollTop += rect.bottom - paneRect.bottom;
			}
		});
	});

	const onExpandedChange = (_expandedWeekIds: Set<string>, newExpandedIds: Set<string>) => {
		if (needle !== '') return;
		for (const id of review.expandedIds) {
			if (!newExpandedIds.has(id)) review.expandedIds.delete(id);
		}
		for (const id of newExpandedIds) review.expandedIds.add(id);
	};

	const onItemSelected = (selectedId: string) => {
		const item = findTreeItem(treeWithCounts, selectedId);
		if (!item) return;
		if (item.kind === 'group') return;
		if (item.kind === 'version' && item.ref) {
			onVersionActivated(item.ref, item.ref.exerciseId, item.ref.submissionId);
			return;
		}
		if (item.kind === 'file' || item.locator) {
			if (item.locator && needle === '' && openVersionKeys(item.locator).size >= 2) {
				if (review.expandedIds.has(selectedId)) review.expandedIds.delete(selectedId);
				else review.expandedIds.add(selectedId);
				return;
			}
			onFileActivated(activationTarget(item));
		} else if (lastAltClick) {
			void review.openAll(selectedId);
		}
	};

	function removeTreeItem(item: FileTreeItem) {
		if (item.kind === 'version') {
			const view = review.fileBlockViews.find((candidate) => candidate.key === item.id);
			if (view) onRemoveBlocks([view.block.id]);
			return;
		}
		onRemoveFile(activationTarget(item));
	}

	/** Assignment-view nodes (exercise-narrowed) only list that assignment's
	 *  own submissions, matching the versions box per-assignment count. */
	function versionItems(base: FileLocator): SubmissionVersion[] {
		return review
			.versionsFor(base)
			.filter((option) => base.exerciseId == null || option.exerciseId === base.exerciseId)
			.map((option) => ({
				ref: pin(base, option.exerciseId, option.submissionId),
				value: `${option.exerciseId}:${option.submissionId}`,
				label:
					formatFullDateTime(option.submissionTime, review.lang) +
					(option.commentCount > 0
						? ` · ${m.code_tree_comment_count({ count: option.commentCount })}`
						: ''),
				group: option.assignmentName,
				points: option.grade,
				maxPoints: option.maxPoints,
				isBest: option.isBest
			}));
	}
</script>

<div class="flex h-full min-h-0 flex-col">
	<div class="flex shrink-0 flex-col gap-1.5 p-2 pb-0">
		<div class="flex items-center gap-1.5 md:hidden">
			<SegmentedControl
				class="min-w-0 flex-1"
				value={settings.value.pane}
				onValueChange={(details) => {
					if (details.value) settings.value.pane = details.value as 'files' | 'outline';
				}}
			>
				<SegmentedControl.Label class="sr-only">
					{m.composer_pane_toggle()}
				</SegmentedControl.Label>
				<SegmentedControl.Control class={cn(segmentedControlClass, 'grid w-full grid-cols-2')}>
					<SegmentedControl.Indicator class={segmentedIndicatorClass} />
					{#each [{ value: 'files', label: m.composer_pane_files, icon: FolderTreeIcon }, { value: 'outline', label: m.composer_pane_document, icon: FileTextIcon }] as const as option (option.value)}
						{@const Icon = option.icon}
						<SegmentedControl.Item
							value={option.value}
							class={cn(segmentedItemClass, 'min-w-0 btn-sm')}
						>
							<SegmentedControl.ItemText
								class={cn(segmentedItemTextClass, 'flex items-center gap-1.5')}
							>
								<Icon class="size-3.5" aria-hidden="true" />
								{option.label()}
							</SegmentedControl.ItemText>
							<SegmentedControl.ItemHiddenInput />
						</SegmentedControl.Item>
					{/each}
				</SegmentedControl.Control>
			</SegmentedControl>
		</div>
		{#if settings.value.pane === 'files'}
			<div class="flex items-center gap-1.5">
				<input
					id="composer-file-filter"
					type="text"
					bind:value={filterState.text}
					placeholder={m.composer_filter_placeholder()}
					aria-label={m.composer_filter_placeholder()}
					class="input h-8 min-w-0 grow bg-surface-50-950 py-1 text-sm"
				/>
				<TreeSettings
					{settings}
					onExpandAll={expandAll}
					onCollapseAll={collapseAll}
					{emptyFileCount}
					{onCloseEmptyFiles}
				/>
			</div>
		{/if}
	</div>
	{#if settings.value.pane === 'outline'}
		<DocumentOutline
			{review}
			{activeBlockId}
			{onActivateTitle}
			{onActivateBlock}
			{onActivateAnnotation}
		/>
	{:else}
		<div
			bind:this={treeScrollEl}
			class="min-h-0 grow overflow-x-clip"
			class:overflow-y-auto={review.treeLoaded}
			class:overflow-hidden={!review.treeLoaded}
			onclickcapture={(event) => (lastAltClick = event.altKey)}
		>
			{#if review.treeLoaded}
				<FileTree
					fileTree={treeWithCounts}
					expandedIds={needle === '' ? review.expandedIds : filterExpandedIds}
					{onExpandedChange}
					{onItemSelected}
					onItemRemove={removeTreeItem}
					commentCounts={revealedCommentCounts}
					openStates={review.openStates}
					activeId={activeTreeId}
					onRevealOpen={activateOpenCount}
					onContextMenu={openContextMenu}
				/>
			{:else}
				<TreeSkeleton />
			{/if}
		</div>
	{/if}
</div>

<AppMenu
	bind:open={contextOpen}
	triggerClass="pointer-events-none fixed top-0 left-0 size-0 opacity-0"
	positioning={{
		placement: 'bottom-start',
		getAnchorRect: () => ({ x: contextPos.x, y: contextPos.y, width: 0, height: 0 })
	}}
>
	{#snippet trigger()}
		<span class="sr-only">{m.composer_pane_files()}</span>
	{/snippet}
	{#if contextItem}
		{@const ci = contextItem}
		{#if contextIsFolder}
			<AppMenuItem onclick={() => void review.openAll(ci.id)}>{m.composer_add_all()}</AppMenuItem>
			<AppMenuItem onclick={() => revealNode(ci)}>{m.composer_reveal_all()}</AppMenuItem>
		{:else}
			<AppMenuItem onclick={() => onFileActivated(activationTarget(ci))}>
				{m.review_add_to_document()}
			</AppMenuItem>
		{/if}
		{#if contextHasOpen}
			<AppMenuItem onclick={() => closeNode(ci)}>{m.composer_remove_all()}</AppMenuItem>
			<AppMenuItem onclick={() => closeNodeEmpty(ci)}>{m.composer_close_empty_files()}</AppMenuItem>
		{/if}
	{/if}
</AppMenu>
