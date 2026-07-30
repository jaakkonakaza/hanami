import { describe, expect, test } from 'vitest';
import type { FileTreeItem } from '$lib/submissions/model/file-tree';
import { countOpenDescendants, withHiddenOpenCounts } from './tree-open-counts';

const openStates = new Map([['module/plain.ts', 'open' as const]]);

const tree: FileTreeItem[] = [
	{
		id: 'module',
		title: 'Module',
		icon: 'folder',
		kind: 'module',
		children: [
			{
				id: 'module/versioned.ts',
				title: 'versioned.ts',
				icon: 'js',
				kind: 'file',
				children: [
					{
						id: 'module/versioned.ts//Assignment',
						title: 'Assignment',
						icon: 'folder',
						kind: 'group',
						children: [
							{
								id: 'module/versioned.ts@1',
								title: 'Submission',
								icon: 'js',
								kind: 'version',
								open: true
							}
						]
					}
				]
			},
			{
				id: 'module/plain.ts',
				title: 'plain.ts',
				icon: 'js',
				kind: 'file'
			}
		]
	}
];

describe('tree open counts', () => {
	test('counts open files once and open versions within assignment groups', () => {
		expect(countOpenDescendants(tree[0], openStates)).toBe(2);
	});

	test('puts a hidden count on the nearest collapsed row only', () => {
		const expanded = new Set(['module', 'module/versioned.ts']);
		const counted = withHiddenOpenCounts(tree, expanded, openStates);
		const module = counted[0];
		const file = module.children![0];
		const assignment = file.children![0];

		expect(module.openFileCount).toBe(0);
		expect(file.openVersionCount).toBe(0);
		expect(assignment.openFileCount).toBe(1);
	});
});
