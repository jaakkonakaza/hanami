import { describe, expect, it } from 'vitest';
import type { FileTreeItem } from '$lib/submissions/model/file-tree';
import { collectFolderIds, filterTree, sortTree } from './tree-view';

const file = (id: string, over: Partial<FileTreeItem> = {}): FileTreeItem => ({
	id,
	title: id.split('/').pop() ?? id,
	icon: 'js',
	kind: 'file',
	...over
});

const folder = (id: string, children: FileTreeItem[], over: Partial<FileTreeItem> = {}) =>
	({
		id,
		title: id.split('/').pop() ?? id,
		icon: 'folder',
		kind: 'module',
		children,
		...over
	}) satisfies FileTreeItem;

const week = (
	id: string,
	title: string,
	children: FileTreeItem[],
	over: Partial<FileTreeItem> = {}
) => ({ id, title, icon: 'book', kind: 'week', children, ...over }) satisfies FileTreeItem;

const tree = (): FileTreeItem[] => [
	week(
		'1',
		'Week 1',
		[
			folder(
				'1/m1',
				[
					file('1/m1/b.py', { latestSubmissionTime: 100, versionCount: 1 }),
					file('1/m1/a.py', { latestSubmissionTime: 300, versionCount: 2 }),
					file('1/m1/none.py', { versionCount: 0 })
				],
				{ latestSubmissionTime: 300 }
			)
		],
		{ latestSubmissionTime: 300 }
	),
	week('2', 'Week 2', [folder('2/m2', [file('2/m2/c.py', { versionCount: 0 })])]),
	week(
		'10',
		'Week 10',
		[
			folder('10/m3', [file('10/m3/d.py', { latestSubmissionTime: 900, versionCount: 3 })], {
				latestSubmissionTime: 900
			})
		],
		{ latestSubmissionTime: 900 }
	)
];

const asJson = (items: FileTreeItem[]) => JSON.stringify(items);

describe('sortTree', () => {
	it('returns the input unchanged for course order', () => {
		const input = tree();
		expect(sortTree(input, 'course')).toBe(input);
	});

	it('sorts every level by latest submission, stampless items last', () => {
		const sorted = sortTree(tree(), 'latest');
		expect(sorted.map((item) => item.id)).toEqual(['10', '1', '2']);
		expect(sorted[1].children![0].children!.map((item) => item.id)).toEqual([
			'1/m1/a.py',
			'1/m1/b.py',
			'1/m1/none.py'
		]);
	});

	it('sorts by name with numeric awareness (Week 2 before Week 10)', () => {
		const sorted = sortTree(tree(), 'name');
		expect(sorted.map((item) => item.title)).toEqual(['Week 1', 'Week 2', 'Week 10']);
		expect(sorted[0].children![0].children!.map((item) => item.title)).toEqual([
			'a.py',
			'b.py',
			'none.py'
		]);
	});

	it('does not mutate the input', () => {
		const input = tree();
		const before = asJson(input);
		sortTree(input, 'latest');
		sortTree(input, 'name');
		expect(asJson(input)).toBe(before);
	});
});

describe('filterTree', () => {
	it('returns the input unchanged without predicates', () => {
		const input = tree();
		expect(filterTree(input, [])).toBe(input);
	});

	it('drops files failing a predicate and prunes folders/weeks left empty', () => {
		const filtered = filterTree(tree(), [(item) => (item.versionCount ?? 0) > 0]);
		expect(filtered.map((item) => item.id)).toEqual(['1', '10']);
		expect(filtered[0].children![0].children!.map((item) => item.id)).toEqual([
			'1/m1/b.py',
			'1/m1/a.py'
		]);
	});

	it('requires every predicate to match', () => {
		const filtered = filterTree(tree(), [
			(item) => (item.versionCount ?? 0) > 0,
			(item) => (item.latestSubmissionTime ?? 0) > 200
		]);
		expect(filtered.map((item) => item.id)).toEqual(['1', '10']);
		expect(filtered[0].children![0].children!.map((item) => item.id)).toEqual(['1/m1/a.py']);
	});

	it('does not mutate the input', () => {
		const input = tree();
		const before = asJson(input);
		filterTree(input, [() => false]);
		expect(asJson(input)).toBe(before);
	});
});

describe('collectFolderIds', () => {
	it('lists week and folder ids depth-first, never files', () => {
		expect(collectFolderIds(tree())).toEqual(['1', '1/m1', '2', '2/m2', '10', '10/m3']);
	});
});
