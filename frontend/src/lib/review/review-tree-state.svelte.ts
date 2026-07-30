import {
	createFileTree,
	type FileTreeItem,
	type TreeViewMode
} from '$lib/submissions/model/file-tree';
import {
	assignmentFileNodeId,
	assignmentNodeId,
	moduleNodeId
} from '$lib/submissions/model/file-tree-ids';
import type { Assignment, Week } from '$lib/course/model/progress';
import type { Block, Document } from '$lib/documents/schema';
import { SvelteSet } from 'svelte/reactivity';
import { fileBaseId, type FileLocator, type FileRef } from '$lib/submissions/model/file-ref';
import { parseFileKeySafely } from './review-document';
import { findTreeItem, isFileTreeItem, treeOrder } from './review-projections';
import { resolveReviewFile, reviewFileVersions, type VersionOption } from './review-versions';

export class ReviewTreeState {
	readonly #language: string;
	#pointsLoaded = false;
	#expansionSeeded = false;

	tree = $state<FileTreeItem[]>([]);
	loaded = $state(false);
	view = $state<TreeViewMode>('module');
	weeks = $state<Week[]>([]);
	readonly expandedIds = new SvelteSet<string>();

	constructor(language: string, initialView: TreeViewMode) {
		this.#language = language;
		this.view = initialView;
	}

	#order = $derived(treeOrder(this.tree));

	orderIndex(baseId: string): number {
		return this.#order.get(baseId) ?? -1;
	}

	setWeeks(weeks: Week[], pointsLoaded: boolean): void {
		this.weeks = weeks;
		this.#pointsLoaded = pointsLoaded;
		this.tree = this.#build();
		this.loaded = true;
	}

	setView(view: TreeViewMode): void {
		const changed = this.view !== view;
		this.view = view;
		if (changed && this.loaded) this.tree = this.#build();
	}

	seedExpansion(blocks: Block[]): void {
		if (this.#expansionSeeded || !this.loaded) return;
		this.#expansionSeeded = true;
		for (const block of blocks) {
			if (block.type !== 'file') continue;
			const ref = block.ref;
			this.expandedIds.add(String(ref.weekId));
			this.expandedIds.add(moduleNodeId(ref.weekId, ref.module));
			this.expandedIds.add(assignmentNodeId(ref.weekId, ref.module, ref.exerciseId));
		}
	}

	toggleFolder(id: string): void {
		if (this.expandedIds.has(id)) this.expandedIds.delete(id);
		else this.expandedIds.add(id);
	}

	async openAll(
		folderId: string,
		openFiles: (targets: readonly (FileLocator | string)[]) => Promise<void>
	): Promise<void> {
		const folder = findTreeItem(this.tree, folderId);
		if (!folder || isFileTreeItem(folder)) return;
		this.expandedIds.add(folder.id);
		const files: FileTreeItem[] = [];
		const collect = (item: FileTreeItem) => {
			for (const child of item.children ?? []) {
				if (isFileTreeItem(child)) {
					if (!child.disabled) files.push(child);
				} else {
					this.expandedIds.add(child.id);
					collect(child);
				}
			}
		};
		collect(folder);
		await openFiles(files.map((file) => file.locator ?? file.id));
	}

	keysInFolder(folderId: string, openKeys: Iterable<string>): string[] {
		const folder = findTreeItem(this.tree, folderId);
		if (!folder || isFileTreeItem(folder)) return [];
		const baseIds = new SvelteSet<string>();
		const exerciseNodeIds = new SvelteSet<string>();
		const collect = (item: FileTreeItem) => {
			for (const child of item.children ?? []) {
				if (!isFileTreeItem(child)) {
					collect(child);
					continue;
				}
				const locator = child.locator;
				if (locator?.exerciseId != null) {
					exerciseNodeIds.add(
						assignmentFileNodeId(
							locator.weekId,
							locator.module,
							locator.filename,
							locator.exerciseId
						)
					);
				} else {
					baseIds.add(locator ? fileBaseId(locator) : child.id);
				}
			}
		};
		collect(folder);
		return [...openKeys].filter((key) => {
			const ref = parseFileKeySafely(key);
			return (
				ref !== null &&
				(baseIds.has(fileBaseId(ref)) ||
					exerciseNodeIds.has(
						assignmentFileNodeId(ref.weekId, ref.module, ref.filename, ref.exerciseId)
					))
			);
		});
	}

	resolve(locator: FileLocator): FileRef | null {
		return resolveReviewFile(this.weeks, locator);
	}

	versions(
		document: Document,
		base: { weekId: number; module: string; filename: string }
	): VersionOption[] {
		return reviewFileVersions(this.weeks, document, base, (assignment) =>
			this.#localizedName(assignment)
		);
	}

	assignment(weekId: number, exerciseId: number): Assignment | undefined {
		return this.weeks
			.find((week) => week.id === weekId)
			?.assignments.find((assignment) => assignment.id === exerciseId);
	}

	localizedName(assignment: Assignment): string {
		return this.#localizedName(assignment);
	}

	#localizedName(assignment: Assignment): string {
		return (
			assignment.name[this.#language] ??
			assignment.name.en ??
			Object.values(assignment.name)[0] ??
			''
		);
	}

	#build(): FileTreeItem[] {
		return createFileTree(this.weeks, this.#pointsLoaded, { view: this.view });
	}
}
