<script lang="ts">
	import FileCodeIcon from '@lucide/svelte/icons/file-code';
	import FileJsonIcon from '@lucide/svelte/icons/file-json';
	import FileTextIcon from '@lucide/svelte/icons/file-text';
	import FileTerminalIcon from '@lucide/svelte/icons/file-terminal';
	import FolderIcon from '@lucide/svelte/icons/folder';
	import FolderOpenIcon from '@lucide/svelte/icons/folder-open';
	import BookMarkedIcon from '@lucide/svelte/icons/book-marked';
	import BookOpenTextIcon from '@lucide/svelte/icons/book-open-text';
	import ImageIcon from '@lucide/svelte/icons/image';
	import PackageIcon from '@lucide/svelte/icons/package';
	import PackageOpenIcon from '@lucide/svelte/icons/package-open';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import LayersIcon from '@lucide/svelte/icons/layers';
	import ChevronRightIcon from '@lucide/svelte/icons/chevron-right';
	import StarIcon from '@lucide/svelte/icons/star';
	import FileCheck2Icon from '@lucide/svelte/icons/file-check-2';
	import FileStackIcon from '@lucide/svelte/icons/file-stack';
	import GitCommitHorizontalIcon from '@lucide/svelte/icons/git-commit-horizontal';
	import XIcon from '@lucide/svelte/icons/x';
	import * as tree from '@zag-js/tree-view';
	import { useMachine, normalizeProps } from '@zag-js/svelte';
	import PointBadge from '$lib/aplus/PointBadge.svelte';
	import CommentBadge from '$lib/annotations/CommentBadge.svelte';
	import { cn } from '$lib/utils/tailwind';
	import type { FileTreeItem } from '$lib/submissions/model/file-tree';
	import type { TreeOpenState } from '$lib/review/tree-open-counts';
	import { m } from '$lib/paraglide/messages';

	type Props = {
		fileTree: FileTreeItem[];
		expandedIds?: Set<string>;
		onExpandedChange: (expandedWeekIds: Set<string>, expandedIds: Set<string>) => void;
		onItemSelected: (selectedId: string) => void;
		activeId?: string;
		onItemRemove?: (item: FileTreeItem) => void;
		commentCounts?: Map<string, number>;
		openStates?: Map<string, TreeOpenState>;
		onRevealOpen?: (item: FileTreeItem) => void;
		onContextMenu?: (nodeId: string, event: MouseEvent) => void;
	};

	let {
		fileTree,
		expandedIds = new Set(),
		onExpandedChange,
		onItemSelected,
		activeId,
		onItemRemove,
		commentCounts,
		openStates,
		onRevealOpen,
		onContextMenu
	}: Props = $props();

	const weekIds = $derived(new Set(fileTree.map((item) => item.id)));

	const ROOT_ID = '';
	const rootNode = $derived<FileTreeItem>({
		id: ROOT_ID,
		title: '',
		icon: 'folder',
		children: fileTree
	});

	const collection = $derived(
		tree.collection<FileTreeItem>({
			rootNode,
			nodeToValue: (node) => node.id,
			nodeToString: (node) => node.title,
			nodeToChildren: (node) => node.children ?? [],
			isNodeDisabled: (node) => node.disabled ?? false
		})
	);
	const service = useMachine(tree.machine, () => ({
		id: 'file-tree',
		collection,
		expandedValue: [...expandedIds],
		selectedValue: activeId ? [activeId] : [],
		expandOnClick: false,
		onExpandedChange: (details: tree.ExpandedChangeDetails<FileTreeItem>) => {
			const next = new Set(details.expandedValue);
			onExpandedChange(next.intersection(weekIds), next);
		},
		onSelectionChange: (details: tree.SelectionChangeDetails<FileTreeItem>) => {
			const selectedId = details.selectedValue.at(-1);
			if (selectedId === undefined) return;
			onItemSelected(selectedId);
		}
	}));

	const api = $derived(tree.connect(service, normalizeProps));

	const isFolder = (item: FileTreeItem) =>
		item.kind !== 'version' &&
		(!!item.children?.length || (item.kind ? item.kind !== 'file' : false));

	const isFileNode = (item: FileTreeItem) => item.kind === 'file' || !!item.locator;
	const isFileBranch = (item: FileTreeItem) => isFileNode(item) && !!item.children?.length;
	const submissionCount = (item: FileTreeItem) => item.versionCount ?? item.children?.length ?? 0;
	const hiddenOpenCount = (item: FileTreeItem) =>
		isFileNode(item) ? (item.openVersionCount ?? 0) : (item.openFileCount ?? 0);

	function toggleExpanded(item: FileTreeItem, expanded: boolean) {
		if (expanded) api.collapse([item.id]);
		else api.expand([item.id]);
	}

	function activateFromPointer(item: FileTreeItem, event: MouseEvent) {
		(event.currentTarget as HTMLElement).focus();
		onItemSelected(item.id);
	}

	function isRemovable(item: FileTreeItem): boolean {
		const state = openStates?.get(item.id);
		return item.open === true || state === 'open' || state === 'loading' || state === 'partial';
	}

	function handleRowKeydown(
		item: FileTreeItem,
		event: KeyboardEvent,
		treeHandler?: (event: KeyboardEvent) => void
	) {
		treeHandler?.(event);
		if (event.key !== 'Backspace' || !onItemRemove || !isRemovable(item)) return;
		event.preventDefault();
		event.stopPropagation();
		onItemRemove(item);
	}

	function fileGlyph(title: string): typeof FileCodeIcon {
		const dot = title.lastIndexOf('.');
		switch (dot < 0 ? '' : title.slice(dot + 1).toLowerCase()) {
			case 'json':
				return FileJsonIcon;
			case 'md':
			case 'markdown':
			case 'txt':
			case 'rst':
				return FileTextIcon;
			case 'sh':
			case 'bash':
			case 'zsh':
			case 'fish':
				return FileTerminalIcon;
			default:
				return FileCodeIcon;
		}
	}

	const rowClass =
		'min-w-0 flex-1 cursor-pointer rounded-md px-2 py-0.5 text-sm outline-none! group-hover/row:bg-surface-100 focus-visible:inset-ring-2 focus-visible:inset-ring-focus-ring dark:group-hover/row:bg-surface-800';
	const rowSelectedClass = 'bg-primary-100-900! font-medium text-surface-950-50!';
	const treeControlSlotClass = 'relative size-[16px] shrink-0';
	const treeControlClass =
		'group/open touch-target absolute top-1/2 left-1/2 z-10 flex size-[16px] -translate-x-1/2 -translate-y-1/2 items-center justify-center text-primary-950 dark:text-primary-300';
	const treeControlVisualClass =
		'flex size-[16px] items-center justify-center rounded transition group-hover/open:bg-surface-200 group-focus/open:bg-surface-200 dark:group-hover/open:bg-surface-700 dark:group-focus/open:bg-surface-700';
</script>

<div
	{...api.getRootProps()}
	class="user-select-none min-w-0"
	oncontextmenu={(event) => {
		const row = (event.target as HTMLElement).closest('[data-tree-node]');
		const id = row?.getAttribute('data-tree-node');
		if (id) onContextMenu?.(id, event);
	}}
>
	<ul {...api.getTreeProps()} class="block w-full min-w-0 list-none py-1 pr-3 pl-1">
		{@render treeNodes(rootNode.children ?? [], [])}
	</ul>
</div>

{#snippet treeItemIcon(item: FileTreeItem, expanded: boolean)}
	{@const icon = item.icon}
	{@const size = 16}
	{@const props = {
		role: 'presentation',
		class: 'shrink-0',
		size
	}}
	{#if openStates?.get(item.id) === 'loading'}
		<span class="animate-spin">
			<LoaderIcon {...props} />
		</span>
	{:else if icon === 'folder'}
		{#if expanded}
			<FolderOpenIcon {...props} />
		{:else}
			<FolderIcon {...props} />
		{/if}
	{:else if icon === 'image'}
		<ImageIcon {...props} />
	{:else if icon === 'book'}
		{#if expanded}
			<BookOpenTextIcon {...props} />
		{:else}
			<BookMarkedIcon {...props} />
		{/if}
	{:else if icon === 'package'}
		{#if expanded}
			<PackageOpenIcon {...props} />
		{:else}
			<PackageIcon {...props} />
		{/if}
	{:else}
		{@const Glyph = fileGlyph(item.title)}
		<Glyph {...props} />
	{/if}
{/snippet}

{#snippet fileCloseGlyph()}
	<span class={treeControlVisualClass}>
		<FileCheck2Icon
			size={16}
			class="group-hover/open:hidden group-focus/open:hidden"
			aria-hidden="true"
		/>
		<XIcon
			size={16}
			class="hidden group-hover/open:block group-focus/open:block"
			aria-hidden="true"
		/>
	</span>
{/snippet}

{#snippet revealOpenControl(item: FileTreeItem)}
	{@const count = hiddenOpenCount(item)}
	{@const closesOnlyOpenItem = count === 1}
	<span class={treeControlSlotClass}>
		<button
			type="button"
			data-open-count-display="count"
			aria-label={m.composer_open_files_count({ count })}
			title={closesOnlyOpenItem ? m.composer_close_file() : m.composer_reveal_all()}
			onclick={(event) => {
				event.stopPropagation();
				const branchControl = event.currentTarget
					.closest<HTMLElement>('[role="treeitem"]')
					?.querySelector<HTMLElement>('[data-part="branch-control"]');
				onRevealOpen?.(item);
				queueMicrotask(() => branchControl?.focus());
			}}
			class={treeControlClass}
		>
			<span
				data-open-count-badge
				class="flex size-[16px] items-center justify-center rounded-full border border-primary-800 font-display text-[0.5625rem] leading-none font-semibold tabular-nums dark:border-primary-400"
				>{count}</span
			>
		</button>
	</span>
{/snippet}

{#snippet versionControl(item: FileTreeItem, expanded: boolean)}
	<button
		type="button"
		aria-expanded={expanded}
		aria-label={m.composer_versions_chip({ count: submissionCount(item) })}
		onclick={(event) => {
			event.stopPropagation();
			const branchControl = event.currentTarget.parentElement?.querySelector<HTMLElement>(
				'[data-part="branch-control"]'
			);
			toggleExpanded(item, expanded);
			queueMicrotask(() => branchControl?.focus());
		}}
		class="touch-target flex min-h-6 shrink-0 items-center gap-0.5 rounded-full bg-surface-200-800 py-0.5 pr-1 pl-1.5 text-xs text-surface-700-300 transition hover:bg-surface-300-700"
	>
		<LayersIcon size={11} aria-hidden="true" />
		{submissionCount(item)}
		<ChevronRightIcon
			size={11}
			class={cn('transition-transform', expanded && 'rotate-90')}
			aria-hidden="true"
		/>
	</button>
{/snippet}

{#snippet removeControl(item: FileTreeItem)}
	<span class={treeControlSlotClass}>
		<button
			type="button"
			data-tree-remove={item.id}
			aria-label={m.composer_in_document()}
			title={m.composer_close_file()}
			onclick={(event) => {
				event.stopPropagation();
				onItemRemove?.(item);
			}}
			class={treeControlClass}
		>
			{@render fileCloseGlyph()}
		</button>
	</span>
{/snippet}

{#snippet rowContent(item: FileTreeItem, expanded: boolean, externalControls = false)}
	{@const commentCount = commentCounts?.get(item.id) ?? 0}
	{@const isSubmission = item.kind === 'version'}
	{@const openCount = hiddenOpenCount(item)}
	<div
		data-open-state={openStates?.get(item.id)}
		data-tree-node={item.id}
		class="flex w-full min-w-0 items-center gap-1.5"
	>
		{#if !externalControls && openCount > 0 && onRevealOpen}
			{@render revealOpenControl(item)}
		{:else if !externalControls && !isFolder(item) && isRemovable(item) && onItemRemove}
			{@render removeControl(item)}
		{:else if !(externalControls && openCount > 0 && onRevealOpen)}
			{#if item.kind === 'group'}
				<FileStackIcon size={16} class="shrink-0" role="presentation" />
			{:else if isSubmission}
				<GitCommitHorizontalIcon size={16} class="shrink-0" role="presentation" />
			{:else}
				{@render treeItemIcon(item, expanded)}
			{/if}
		{/if}
		<span class="min-w-0 flex-1 truncate select-none">{item.title}</span>
		{#if isFileBranch(item) && !externalControls}
			{@render versionControl(item, expanded)}
		{/if}
		{#if item.isBest}
			<StarIcon
				size={12}
				class="shrink-0 fill-current text-primary-500"
				aria-label={m.code_versions_best_badge()}
			/>
		{/if}
		{#if item.open || commentCount > 0 || item.points !== undefined}
			<span class="z-10 flex shrink-0 items-center gap-1">
				{#if commentCount > 0}
					<CommentBadge count={commentCount} />
				{/if}
				{#if isSubmission}
					{#if item.points !== undefined}
						<PointBadge
							points={item.points}
							maxPoints={item.maxPoints!}
							loaded={item.pointsLoaded}
						/>
					{/if}
				{:else}
					{@const expandPoints = !isFileBranch(item)}
					<span
						class={cn(
							'flex w-2.5 shrink-0 items-center justify-end',
							expandPoints && 'group-focus-within/row:w-auto group-hover/row:w-auto'
						)}
					>
						{#if item.points !== undefined}
							{@const dotColor =
								item.pointsLoaded === false
									? 'bg-surface-300 dark:bg-surface-600'
									: item.maxPoints !== undefined && item.points === item.maxPoints
										? 'bg-success-400 dark:bg-success-800'
										: item.points === 0
											? 'bg-error-400 dark:bg-error-800'
											: 'bg-warning-400 dark:bg-warning-700'}
							<span
								class={cn(
									'size-2.5 shrink-0 rounded-full',
									dotColor,
									expandPoints && 'group-focus-within/row:hidden group-hover/row:hidden'
								)}
								aria-hidden="true"
							></span>
							{#if expandPoints}
								<span class="hidden group-focus-within/row:inline-flex group-hover/row:inline-flex">
									<PointBadge
										points={item.points}
										maxPoints={item.maxPoints!}
										loaded={item.pointsLoaded}
									/>
								</span>
							{/if}
						{/if}
					</span>
				{/if}
			</span>
		{/if}
	</div>
{/snippet}

{#snippet treeNodes(items: FileTreeItem[], indexPath: number[])}
	{#each items as item, index (item.id)}
		{@const path = [...indexPath, index]}
		{@const state = api.getNodeState({ node: item, indexPath: path })}
		{@const folder = isFolder(item)}
		<li
			role="none"
			class={cn(
				'min-w-0 rounded-sm first:mt-0',
				item.disabled && 'pointer-events-none opacity-50 grayscale'
			)}
		>
			{#if folder}
				{@const branchControl = api.getBranchControlProps({ node: item, indexPath: path })}
				<div {...api.getBranchProps({ node: item, indexPath: path })} class="block">
					<div
						class="group/row flex w-full min-w-0 items-center py-0"
						style={`padding-left: ${(state.depth - 1) * 0.75}rem;`}
					>
						<div
							class={cn(
								rowClass,
								'flex items-center gap-1.5 focus-within:inset-ring-2 focus-within:inset-ring-focus-ring',
								item.id === activeId && !item.disabled && rowSelectedClass
							)}
						>
							{#if hiddenOpenCount(item) > 0 && onRevealOpen}
								{@render revealOpenControl(item)}
							{/if}
							<div
								{...branchControl}
								aria-keyshortcuts={isRemovable(item) ? 'Backspace' : undefined}
								onkeydown={(event) =>
									handleRowKeydown(
										item,
										event,
										branchControl.onkeydown as ((event: KeyboardEvent) => void) | undefined
									)}
								onclick={(event) => {
									activateFromPointer(item, event);
									if (!isFileNode(item)) toggleExpanded(item, state.expanded);
								}}
								class="min-w-0 flex-1 rounded-none bg-transparent! p-0! text-inherit! outline-none! hover:bg-transparent!"
							>
								{@render rowContent(item, state.expanded, true)}
							</div>
							{#if isFileBranch(item)}
								{@render versionControl(item, state.expanded)}
							{/if}
						</div>
					</div>
					{#if item.children?.length && state.expanded}
						<ul
							{...api.getBranchContentProps({ node: item, indexPath: path })}
							class="relative block w-full min-w-0 list-none p-0"
						>
							<li
								aria-hidden="true"
								class="absolute top-2 bottom-2 w-px bg-surface-300-700"
								style={`left: ${0.5 + (state.depth - 1) * 0.75}rem`}
							></li>
							{@render treeNodes(item.children, path)}
						</ul>
					{/if}
				</div>
			{:else}
				{@const itemProps = api.getItemProps({ node: item, indexPath: path })}
				<div
					class="group/row flex w-full min-w-0 items-center py-0"
					style={`padding-left: ${(state.depth - 1) * 0.75}rem;`}
				>
					<div
						{...itemProps}
						aria-keyshortcuts={isRemovable(item) ? 'Backspace' : undefined}
						onclick={(event) => {
							activateFromPointer(item, event);
						}}
						onkeydown={(event) =>
							handleRowKeydown(
								item,
								event,
								itemProps.onkeydown as ((event: KeyboardEvent) => void) | undefined
							)}
						class={cn(rowClass, item.id === activeId && !item.disabled && rowSelectedClass)}
					>
						{@render rowContent(item, state.expanded)}
					</div>
				</div>
			{/if}
		</li>
	{/each}
{/snippet}
