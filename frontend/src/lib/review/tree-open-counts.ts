import type { FileTreeItem } from '$lib/submissions/model/file-tree';

export type TreeOpenState = 'closed' | 'loading' | 'open' | 'partial';

const isFileNode = (item: FileTreeItem) => item.kind === 'file' || item.locator !== undefined;
const isOpenVersion = (item: FileTreeItem) => item.kind === 'version' && item.open === true;

function countOpenVersions(item: FileTreeItem): number {
	return (item.children ?? []).reduce((count, child) => {
		if (isOpenVersion(child)) return count + 1;
		return count + countOpenVersions(child);
	}, 0);
}

export function isTreeFileOpen(
	item: FileTreeItem,
	openStates: ReadonlyMap<string, TreeOpenState>
): boolean {
	if (item.children) return countOpenVersions(item) > 0;
	const state = openStates.get(item.id);
	return state === 'open' || state === 'loading' || state === 'partial';
}

export function countOpenDescendants(
	item: FileTreeItem,
	openStates: ReadonlyMap<string, TreeOpenState>
): number {
	return (item.children ?? []).reduce((count, child) => {
		if (isOpenVersion(child)) return count + 1;
		if (isFileNode(child)) return count + Number(isTreeFileOpen(child, openStates));
		return count + countOpenDescendants(child, openStates);
	}, 0);
}

export function withHiddenOpenCounts(
	items: FileTreeItem[],
	expandedIds: ReadonlySet<string>,
	openStates: ReadonlyMap<string, TreeOpenState>
): FileTreeItem[] {
	return items.map((item) => {
		if (!item.children) return item;
		const children = withHiddenOpenCounts(item.children, expandedIds, openStates);
		if (isFileNode(item)) {
			return {
				...item,
				children,
				openVersionCount: expandedIds.has(item.id) ? 0 : countOpenVersions(item)
			};
		}
		return {
			...item,
			children,
			openFileCount: expandedIds.has(item.id) ? 0 : countOpenDescendants(item, openStates)
		};
	});
}
