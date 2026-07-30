<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { FileTreeItem } from '$lib/submissions/model/file-tree';
	import type { TreeOpenState } from '$lib/review/tree-open-counts';
	import FileTree from './FileTree.svelte';

	const fileTree: FileTreeItem[] = [
		{
			id: 'week-4',
			title: 'Week 4',
			icon: 'book',
			kind: 'week',
			children: [
				{
					id: 'assignment-4',
					title: 'Pathfinding assignment',
					icon: 'package',
					kind: 'module',
					children: [
						{
							id: 'src/main.ts',
							title: 'main.ts',
							icon: 'js',
							kind: 'file',
							points: 8,
							maxPoints: 10,
							pointsLoaded: true
						},
						{
							id: 'src/graph.ts',
							title: 'graph.ts',
							icon: 'js',
							kind: 'file',
							versionCount: 2,
							children: [
								{
									id: 'src/graph.ts@2',
									title: 'Submission 2 · 14:32',
									icon: 'js',
									kind: 'version',
									points: 10,
									maxPoints: 10,
									pointsLoaded: true,
									isBest: true,
									open: true
								},
								{
									id: 'src/graph.ts@1',
									title: 'Submission 1 · 11:08',
									icon: 'js',
									kind: 'version',
									points: 6,
									maxPoints: 10,
									pointsLoaded: true
								}
							]
						},
						{
							id: 'assets/diagram.png',
							title: 'diagram.png',
							icon: 'image',
							kind: 'file'
						},
						{
							id: 'generated/output.txt',
							title: 'generated output.txt',
							icon: 'js',
							kind: 'file',
							disabled: true
						}
					]
				}
			]
		}
	];

	const expandedIds = new Set(['week-4', 'assignment-4', 'src/graph.ts']);
	const commentCounts = new Map([
		['src/main.ts', 2],
		['src/graph.ts@2', 3]
	]);
	const openStates: Map<string, TreeOpenState> = new Map([
		['src/main.ts', 'partial'],
		['assets/diagram.png', 'loading']
	]);

	const { Story } = defineMeta({
		title: 'Files/File tree',
		component: FileTree,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Submission states" asChild>
	<div
		class="w-[28rem] max-w-[92vw] rounded-xl border border-surface-300-700 bg-surface-50-950 p-2"
	>
		<FileTree
			{fileTree}
			{expandedIds}
			{commentCounts}
			{openStates}
			activeId="src/graph.ts@2"
			onExpandedChange={() => undefined}
			onItemSelected={() => undefined}
			onItemRemove={() => undefined}
			onRevealOpen={() => undefined}
		/>
	</div>
</Story>
