import type { FileTreeItem } from '$lib/submissions/model/file-tree';
import {
	assignmentFileNodeId,
	assignmentNodeId,
	moduleNodeId
} from '$lib/submissions/model/file-tree-ids';
import type { Annotation, Document } from '$lib/documents/schema';
import type { LoadedFile } from './review-files';
import { countNonEmptyAnnotations, parseFileKeySafely } from './review-document';
import { fileBaseId, fileKey, type FileRef } from '$lib/submissions/model/file-ref';

export type FileCacheEntry = LoadedFile | 'loading' | 'error';
export type FileOpenState = 'closed' | 'loading' | 'open' | 'partial';

export const isFileTreeItem = (item: FileTreeItem): boolean =>
	item.kind ? item.kind === 'file' : !item.children;

export const findTreeItem = (tree: FileTreeItem[], id: string): FileTreeItem | null => {
	for (const item of tree) {
		if (item.id === id) return item;
		if (item.children) {
			const found = findTreeItem(item.children, id);
			if (found) return found;
		}
	}
	return null;
};

export const annotationCountsBy = (
	fileAnnotations: Record<string, Annotation[]>,
	idsFor: (ref: FileRef) => string[]
): Map<string, number> => {
	const counts = new Map<string, number>();
	for (const [key, annotations] of Object.entries(fileAnnotations)) {
		const count = countNonEmptyAnnotations(annotations);
		if (count === 0) continue;
		const ref = parseFileKeySafely(key);
		if (!ref) continue;
		for (const id of idsFor(ref)) counts.set(id, (counts.get(id) ?? 0) + count);
	}
	return counts;
};

export const treeOrder = (tree: FileTreeItem[]): Map<string, number> => {
	const order = new Map<string, number>();
	let index = 0;
	const walk = (items: FileTreeItem[]) => {
		for (const item of items) {
			if (isFileTreeItem(item)) {
				if (item.locator) {
					const baseId = fileBaseId(item.locator);
					if (!order.has(baseId)) order.set(baseId, index);
				}
				order.set(item.id, index++);
			}
			if (item.children) walk(item.children);
		}
	};
	walk(tree);
	return order;
};

export const openStates = (
	tree: FileTreeItem[],
	openKeys: ReadonlySet<string>,
	cache: ReadonlyMap<string, FileCacheEntry>
): Map<string, FileOpenState> => {
	const states = new Map<string, FileOpenState>();
	for (const key of openKeys) {
		const ref = parseFileKeySafely(key);
		if (!ref) continue;
		const entry = cache.get(key);
		const state = entry !== undefined && entry !== 'loading' ? 'open' : 'loading';
		const baseId = fileBaseId(ref);
		if (state === 'open' || !states.has(baseId)) states.set(baseId, state);
		const assignmentId = assignmentFileNodeId(ref.weekId, ref.module, ref.filename, ref.exerciseId);
		if (state === 'open' || !states.has(assignmentId)) states.set(assignmentId, state);
	}

	const aggregate = (item: FileTreeItem): { total: number; open: number; nonClosed: number } => {
		if (isFileTreeItem(item)) {
			if (item.disabled) return { total: 0, open: 0, nonClosed: 0 };
			const state = states.get(item.id);
			return {
				total: 1,
				open: state === 'open' ? 1 : 0,
				nonClosed: state !== undefined ? 1 : 0
			};
		}
		const result = { total: 0, open: 0, nonClosed: 0 };
		for (const child of item.children ?? []) {
			const childResult = aggregate(child);
			result.total += childResult.total;
			result.open += childResult.open;
			result.nonClosed += childResult.nonClosed;
		}
		if (result.total > 0) {
			if (result.open === result.total) states.set(item.id, 'open');
			else if (result.nonClosed > 0) states.set(item.id, 'partial');
		}
		return result;
	};
	for (const item of tree) aggregate(item);
	return states;
};

export const orphanedAnnotationKeys = (document: Document): string[] => {
	const blockKeys = new Set(
		document.blocks.filter((block) => block.type === 'file').map((block) => fileKey(block.ref))
	);
	return Object.entries(document.fileAnnotations)
		.filter(
			([key, annotations]) => countNonEmptyAnnotations(annotations) > 0 && !blockKeys.has(key)
		)
		.map(([key]) => key);
};

export const commentCountIds = (ref: FileRef): string[] => [
	fileBaseId(ref),
	moduleNodeId(ref.weekId, ref.module),
	String(ref.weekId)
];

export const assignmentCommentCountIds = (ref: FileRef): string[] => [
	assignmentFileNodeId(ref.weekId, ref.module, ref.filename, ref.exerciseId),
	assignmentNodeId(ref.weekId, ref.module, ref.exerciseId)
];
