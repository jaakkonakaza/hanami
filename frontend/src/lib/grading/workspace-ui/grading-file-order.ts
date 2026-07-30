import { isImageFilename } from '$lib/files/images';
import { parseFileKey } from '$lib/submissions/model/file-ref';
import type { FileTreeItem } from '$lib/submissions/model/file-tree';

const folderId = (path: string) => `grading-folder:${path}`;

const sortTree = (items: FileTreeItem[]) => {
	items.sort(
		(a, b) => Number(!!b.children) - Number(!!a.children) || a.title.localeCompare(b.title)
	);
	for (const item of items) {
		if (item.children) sortTree(item.children);
	}
};

export function buildGradingFileTree(fileKeys: Iterable<string>): FileTreeItem[] {
	const roots: FileTreeItem[] = [];
	for (const key of fileKeys) {
		const filename = parseFileKey(key).filename;
		const parts = filename.split('/').filter(Boolean);
		let children = roots;
		let path = '';
		for (const part of parts.slice(0, -1)) {
			path = path ? `${path}/${part}` : part;
			let folder = children.find((item) => item.id === folderId(path));
			if (!folder) {
				folder = {
					id: folderId(path),
					title: part,
					icon: 'folder',
					kind: 'module',
					children: []
				};
				children.push(folder);
			}
			children = folder.children!;
		}
		children.push({
			id: key,
			title: parts.at(-1) ?? filename,
			icon: isImageFilename(filename) ? 'image' : 'js',
			kind: 'file'
		});
	}
	sortTree(roots);
	return roots;
}

function flattenFileKeys(items: FileTreeItem[], keys: string[]) {
	for (const item of items) {
		if (item.children) flattenFileKeys(item.children, keys);
		else keys.push(item.id);
	}
}

export function orderGradingFileViews<T extends { key: string }>(views: Iterable<T>): T[] {
	const byKey = new Map(Array.from(views, (view) => [view.key, view]));
	const keys: string[] = [];
	flattenFileKeys(buildGradingFileTree(byKey.keys()), keys);
	return keys.flatMap((key) => {
		const view = byKey.get(key);
		return view ? [view] : [];
	});
}
