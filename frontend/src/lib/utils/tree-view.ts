import type { FileTreeItem } from '$lib/submissions/model/file-tree';

/** File-tree presentation transforms. Inputs are never mutated. */

export type TreeSortMode = 'course' | 'latest' | 'name';

export type TreeFilePredicate = (item: FileTreeItem) => boolean;

const isFileItem = (item: FileTreeItem): boolean =>
	item.kind ? item.kind === 'file' : !item.children;

/** Most recent first, with undated items last and course order breaking ties. */
const byLatest = (a: FileTreeItem, b: FileTreeItem): number => {
	const timeA = a.latestSubmissionTime;
	const timeB = b.latestSubmissionTime;
	if (timeA === undefined && timeB === undefined) return 0;
	if (timeA === undefined) return 1;
	if (timeB === undefined) return -1;
	return timeB - timeA;
};

/** Numeric-aware alphabetical order, so "Week 2" precedes "Week 10". */
const byName = (a: FileTreeItem, b: FileTreeItem): number =>
	a.title.localeCompare(b.title, undefined, { numeric: true, sensitivity: 'base' });

/** Sorts every tree level. Course order returns the original tree. */
export const sortTree = (items: FileTreeItem[], mode: TreeSortMode): FileTreeItem[] => {
	if (mode === 'course') return items;
	const compare = mode === 'name' ? byName : byLatest;
	const walk = (level: FileTreeItem[]): FileTreeItem[] =>
		level
			.map((item) => (item.children ? { ...item, children: walk(item.children) } : item))
			.sort(compare);
	return walk(items);
};

/** Keeps matching files and removes folders left without file descendants. */
export const filterTree = (
	items: FileTreeItem[],
	predicates: TreeFilePredicate[]
): FileTreeItem[] => {
	if (predicates.length === 0) return items;
	const walk = (level: FileTreeItem[]): FileTreeItem[] =>
		level.flatMap((item) => {
			if (isFileItem(item)) {
				return predicates.every((predicate) => predicate(item)) ? [item] : [];
			}
			const children = walk(item.children ?? []);
			return children.length > 0 ? [{ ...item, children }] : [];
		});
	return walk(items);
};

/** Folder IDs in depth-first order for the controlled expansion set. */
export const collectFolderIds = (items: FileTreeItem[]): string[] => {
	const ids: string[] = [];
	const walk = (level: FileTreeItem[]) => {
		for (const item of level) {
			if (!isFileItem(item)) {
				ids.push(item.id);
				walk(item.children ?? []);
			}
		}
	};
	walk(items);
	return ids;
};
