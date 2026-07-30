<script lang="ts">
	import { SvelteSet } from 'svelte/reactivity';
	import FileTree from './FileTree.svelte';
	import type { FileTreeItem } from '$lib/submissions/model/file-tree';

	const fileTree: FileTreeItem[] = [
		{
			id: 'module',
			title: 'Module',
			icon: 'folder',
			kind: 'module',
			openFileCount: 2,
			children: [
				{
					id: 'module/versioned.ts',
					title: 'versioned.ts',
					icon: 'js',
					kind: 'file',
					versionCount: 2,
					openVersionCount: 1,
					children: [
						{
							id: 'module/versioned.ts@1',
							title: 'First submission',
							icon: 'js',
							kind: 'version',
							open: true
						},
						{
							id: 'module/versioned.ts@2',
							title: 'Second submission',
							icon: 'js',
							kind: 'version',
							open: true
						}
					]
				}
			]
		},
		{
			id: 'single-group',
			title: 'Single open descendant',
			icon: 'folder',
			kind: 'module',
			openFileCount: 1,
			children: [
				{
					id: 'single-group/plain.ts',
					title: 'plain.ts',
					icon: 'js',
					kind: 'file'
				}
			]
		}
	];

	const expandedIds = new SvelteSet(['module', 'module/versioned.ts']);
	let activeId = $state('module/versioned.ts');

	function selectItem(selectedId: string) {
		activeId = selectedId;
		if (selectedId !== 'module/versioned.ts') return;
		if (expandedIds.has(selectedId)) expandedIds.delete(selectedId);
		else expandedIds.add(selectedId);
	}
</script>

<FileTree
	{fileTree}
	{expandedIds}
	{activeId}
	onExpandedChange={(_weeks, expanded) => {
		expandedIds.clear();
		for (const id of expanded) expandedIds.add(id);
	}}
	onItemSelected={selectItem}
	onItemRemove={() => undefined}
	onRevealOpen={() => undefined}
/>
