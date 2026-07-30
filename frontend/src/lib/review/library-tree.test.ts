import { describe, expect, it } from 'vitest';
import type { FileTreeItem } from '$lib/submissions/model/file-tree';
import {
	blockIdsWithinTreeItem,
	filterFileTreeByTitle,
	treeAncestorIds,
	withSubmissionVersionNodes
} from './library-tree';

const tree: FileTreeItem[] = [
	{
		id: 'week',
		title: 'Week 1',
		icon: 'book',
		children: [
			{
				id: 'module',
				title: 'Algorithms',
				icon: 'folder',
				children: [
					{
						id: 'file',
						title: 'search.ts',
						icon: 'js',
						versionCount: 2,
						locator: { weekId: 1, module: 'Algorithms', filename: 'search.ts' }
					}
				]
			}
		]
	}
];

describe('library tree projection', () => {
	it('keeps matching files with their ancestors', () => {
		const filtered = filterFileTreeByTitle(tree, 'search');
		expect(filtered[0].children?.[0].children?.[0].id).toBe('file');
		expect(filterFileTreeByTitle(tree, 'missing')).toEqual([]);
	});

	it('finds ancestors without including the target', () => {
		expect(treeAncestorIds(tree, 'file')).toEqual(['week', 'module']);
		expect(treeAncestorIds(tree, 'missing')).toBeNull();
	});

	it('maps open document blocks by file identity', () => {
		expect(
			blockIdsWithinTreeItem(tree[0], [
				{
					block: {
						id: 'block-1',
						ref: {
							weekId: 1,
							module: 'Algorithms',
							filename: 'search.ts',
							exerciseId: 3,
							submissionId: 7
						}
					}
				}
			])
		).toEqual(['block-1']);
	});

	it('groups versions by assignment and marks open submissions', () => {
		const projected = withSubmissionVersionNodes(
			tree,
			(locator) => [
				{
					value: '3:7',
					label: 'First',
					group: 'Search',
					points: 3,
					maxPoints: 5,
					ref: { ...locator, exerciseId: 3, submissionId: 7 }
				},
				{
					value: '4:8',
					label: 'Second',
					group: 'Sort',
					points: 5,
					maxPoints: 5,
					ref: { ...locator, exerciseId: 4, submissionId: 8 }
				}
			],
			() => new Set(['1/Algorithms/search.ts@3:7'])
		);
		const groups = projected[0].children?.[0].children?.[0].children;
		expect(groups?.map(({ title }) => title)).toEqual(['Search', 'Sort']);
		expect(groups?.[0].children?.[0].open).toBe(true);
	});
});
