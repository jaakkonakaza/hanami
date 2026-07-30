import type { FileTreeItem } from '$lib/submissions/model/file-tree';
import type { SubmissionItem } from '$lib/submissions/model/submission-item';
import {
	fileBaseId,
	fileKey,
	type FileLocator,
	type FileRef
} from '$lib/submissions/model/file-ref';

export type SubmissionVersion = SubmissionItem & { ref: FileRef };

export function filterFileTreeByTitle(items: FileTreeItem[], needle: string): FileTreeItem[] {
	return items.flatMap((item) => {
		const matches = item.title.toLowerCase().includes(needle);
		if (!item.children) return matches ? [item] : [];
		const children = filterFileTreeByTitle(item.children, needle);
		if (children.length > 0) return [{ ...item, children }];
		return matches ? [{ ...item, children: item.children }] : [];
	});
}

export function treeAncestorIds(
	items: FileTreeItem[],
	id: string,
	trail: string[] = []
): string[] | null {
	for (const item of items) {
		if (item.id === id) return trail;
		if (item.children) {
			const found = treeAncestorIds(item.children, id, [...trail, item.id]);
			if (found) return found;
		}
	}
	return null;
}

export function blockIdsWithinTreeItem(
	item: FileTreeItem,
	views: { block: { id: string; ref: FileRef } }[]
): string[] {
	const bases = new Set<string>();
	const collect = (node: FileTreeItem) => {
		if (node.locator) bases.add(fileBaseId(node.locator));
		else if (node.children && node.kind !== 'file') node.children.forEach(collect);
	};
	collect(item);
	return views.filter(({ block }) => bases.has(fileBaseId(block.ref))).map(({ block }) => block.id);
}

function versionChildren(
	item: FileTreeItem,
	versions: SubmissionVersion[],
	openKeys: ReadonlySet<string>
): FileTreeItem[] {
	const toNode = (version: SubmissionVersion): FileTreeItem => {
		const key = fileKey(version.ref);
		return {
			id: key,
			kind: 'version',
			ref: version.ref,
			title: version.label,
			icon: item.icon,
			points: version.points,
			maxPoints: version.maxPoints,
			isBest: version.isBest,
			open: openKeys.has(key)
		};
	};
	const groups = new Map<string, SubmissionVersion[]>();
	for (const version of versions) {
		groups.set(version.group, [...(groups.get(version.group) ?? []), version]);
	}
	if (groups.size <= 1) return versions.map(toNode);
	return [...groups].map(([group, entries]) => ({
		id: `${item.id}//${group}`,
		title: group,
		icon: 'folder',
		kind: 'group',
		children: entries.map(toNode)
	}));
}

export function withSubmissionVersionNodes(
	items: FileTreeItem[],
	versionsFor: (locator: FileLocator) => SubmissionVersion[],
	openKeysFor: (locator: FileLocator) => ReadonlySet<string>
): FileTreeItem[] {
	return items.map((item) => {
		if (item.children) {
			return {
				...item,
				children: withSubmissionVersionNodes(item.children, versionsFor, openKeysFor)
			};
		}
		if ((item.versionCount ?? 0) <= 1 || !item.locator) return item;
		return {
			...item,
			children: versionChildren(item, versionsFor(item.locator), openKeysFor(item.locator))
		};
	});
}
