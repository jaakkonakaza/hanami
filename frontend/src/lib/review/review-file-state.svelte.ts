import { SvelteMap, SvelteSet } from 'svelte/reactivity';
import type { Document, FileBlock } from '$lib/documents/schema';
import type { FileData } from '$lib/files/models';
import { moduleNodeId } from '$lib/submissions/model/file-tree-ids';
import type { FileLocator, FileRef } from '$lib/submissions/model/file-ref';
import { fileBaseId, fileKey, parseBaseId, pin } from '$lib/submissions/model/file-ref';
import type { LoadedFile, LoadFilesFn } from './review-files';
import { REVIEW_FILE_LOAD_CONCURRENCY, ReviewFileCache } from './review-file-cache.svelte';
import { parseFileKeySafely } from './review-document';
import type { ReviewTreeState } from './review-tree-state.svelte';

export type ReviewFileViewState = 'loading' | 'error' | 'ready';

export type FileBlockView = {
	block: FileBlock;
	key: string;
	state: ReviewFileViewState;
	fileData: FileData | null;
};

export type OpenFileView = {
	key: string;
	baseId: string;
	state: ReviewFileViewState;
	fileData: FileData | null;
};

type ReviewFileStateOptions = {
	courseId: number;
	openSource: 'keys' | 'blocks';
	document: () => Document;
	tree: ReviewTreeState;
	loadFiles: LoadFilesFn;
	initialFiles: LoadedFile[];
	deferInitialPrefetch: boolean;
	cacheMaxBytes?: number;
	markUnsaved: () => void;
	addFileBlock: (ref: FileRef) => FileBlock | null;
	removeFileBlock: (blockId: string) => void;
};

export class ReviewFileState {
	readonly openKeys = new SvelteSet<string>();
	readonly cache = new SvelteMap<string, LoadedFile | 'loading' | 'error'>();
	hideTemplateFiles = $state(false);

	readonly #openSource: 'keys' | 'blocks';
	readonly #document: () => Document;
	readonly #tree: ReviewTreeState;
	readonly #markUnsaved: () => void;
	readonly #addFileBlock: (ref: FileRef) => FileBlock | null;
	readonly #removeFileBlock: (blockId: string) => void;
	readonly #cache: ReviewFileCache;
	#initialPrefetchDone = false;
	#initialPrefetchPending: boolean;

	constructor(options: ReviewFileStateOptions) {
		this.#openSource = options.openSource;
		this.#document = options.document;
		this.#tree = options.tree;
		this.#markUnsaved = options.markUnsaved;
		this.#addFileBlock = options.addFileBlock;
		this.#removeFileBlock = options.removeFileBlock;
		this.#initialPrefetchPending = options.deferInitialPrefetch;
		this.#cache = new ReviewFileCache(options.courseId, options.loadFiles, this.cache, {
			maxBytes: options.cacheMaxBytes,
			retainedKeys: () => this.#retainedKeys()
		});
		this.#cache.seed(options.initialFiles);
	}

	#openSet = $derived.by((): ReadonlySet<string> => {
		if (this.#openSource === 'blocks') {
			return new SvelteSet(
				this.#document()
					.blocks.filter((block): block is FileBlock => block.type === 'file')
					.map((block) => fileKey(block.ref))
			);
		}
		return this.openKeys;
	});

	get openSet(): ReadonlySet<string> {
		return this.#openSet;
	}

	get fileBlockViews(): FileBlockView[] {
		return this.#document()
			.blocks.filter((block): block is FileBlock => block.type === 'file')
			.map((block) => {
				const key = fileKey(block.ref);
				return { block, key, ...this.#viewFor(key, block.ref) };
			});
	}

	#openFileViews = $derived.by((): OpenFileView[] => {
		const views: OpenFileView[] = [];
		for (const key of this.#openSet) {
			const ref = parseFileKeySafely(key);
			if (ref)
				views.push({
					key,
					baseId: fileBaseId(ref),
					...this.#viewFor(key, ref)
				});
		}
		return views
			.map((view, index) => ({ view, index }))
			.sort((a, b) => {
				const indexA = this.#tree.orderIndex(a.view.baseId);
				const indexB = this.#tree.orderIndex(b.view.baseId);
				const orderA = indexA < 0 ? Number.MAX_SAFE_INTEGER : indexA;
				const orderB = indexB < 0 ? Number.MAX_SAFE_INTEGER : indexB;
				return orderA - orderB || a.index - b.index;
			})
			.map(({ view }) => view);
	});

	get openFileViews(): OpenFileView[] {
		return this.#openFileViews;
	}

	#visibleOpenFileViews = $derived(
		this.hideTemplateFiles
			? this.#openFileViews.filter((view) => !view.fileData?.matchesTemplate)
			: this.#openFileViews
	);

	get visibleOpenFileViews(): OpenFileView[] {
		return this.#visibleOpenFileViews;
	}

	get hiddenTemplateFileCount(): number {
		return this.#openFileViews.length - this.#visibleOpenFileViews.length;
	}

	get templateMatchCount(): number {
		return this.#openFileViews.filter((view) => view.fileData?.matchesTemplate).length;
	}

	prefetchInitialDocumentFiles(): void {
		if (this.#initialPrefetchDone || this.#initialPrefetchPending) return;
		this.#initialPrefetchDone = true;
		this.prefetch(
			this.#document()
				.blocks.filter((block): block is FileBlock => block.type === 'file')
				.map((block) => block.ref)
		);
	}

	resolveInitialFiles(files: LoadedFile[]): void {
		this.#cache.seed(files);
		this.#initialPrefetchPending = false;
		this.prefetchInitialDocumentFiles();
	}

	async open(target: FileLocator | FileRef | string): Promise<string | null> {
		const opened = this.#registerOpen(target);
		if (!opened) return null;
		await this.#cache.load(opened.ref);
		return opened.key;
	}

	async openMany(targets: readonly (FileLocator | FileRef | string)[]): Promise<void> {
		const refs: FileRef[] = [];
		for (const target of targets) {
			const opened = this.#registerOpen(target);
			if (opened) refs.push(opened.ref);
		}
		await this.#cache.loadMany(refs, REVIEW_FILE_LOAD_CONCURRENCY);
	}

	#registerOpen(target: FileLocator | FileRef | string): { key: string; ref: FileRef } | null {
		let locator: FileLocator;
		try {
			locator = typeof target === 'string' ? parseBaseId(target) : target;
		} catch {
			return null;
		}
		const baseId = fileBaseId(locator);
		const existing = this.#document().blocks.find(
			(block): block is FileBlock =>
				block.type === 'file' &&
				fileBaseId(block.ref) === baseId &&
				(locator.exerciseId == null || block.ref.exerciseId === locator.exerciseId)
		);
		const explicitRef =
			typeof target !== 'string' && 'submissionId' in target ? (target as FileRef) : null;
		const ref = existing?.ref ?? explicitRef ?? this.#tree.resolve(locator);
		if (!ref) return null;
		const key = fileKey(ref);
		if (this.#openSource === 'blocks') {
			if (!existing) this.#addFileBlock(ref);
		} else {
			this.openKeys.add(key);
		}
		return { key, ref };
	}

	close(key: string): void {
		if (this.#openSource === 'blocks') {
			const block = this.#document().blocks.find(
				(candidate): candidate is FileBlock =>
					candidate.type === 'file' && fileKey(candidate.ref) === key
			);
			if (block) this.#removeFileBlock(block.id);
			this.#cache.prune();
			return;
		}
		this.openKeys.delete(key);
		this.#cache.prune();
	}

	async switchOpenVersion(
		key: string,
		to: { exerciseId: number; submissionId: number }
	): Promise<string | null> {
		const ref = parseFileKeySafely(key);
		if (!ref) return null;
		if (this.#openSource === 'blocks') {
			const block = this.#document().blocks.find(
				(candidate): candidate is FileBlock =>
					candidate.type === 'file' && fileKey(candidate.ref) === key
			);
			if (block) {
				await this.switchBlockVersion(block.id, to);
				const updated = this.#document().blocks.find(
					(candidate): candidate is FileBlock =>
						candidate.type === 'file' && candidate.id === block.id
				);
				return updated ? fileKey(updated.ref) : null;
			}
		}
		const newRef = pin(ref, to.exerciseId, to.submissionId);
		const newKey = fileKey(newRef);
		if (newKey !== key) {
			this.openKeys.delete(key);
			this.openKeys.add(newKey);
		}
		await this.#cache.load(newRef);
		return newKey;
	}

	async switchBlockVersion(
		blockId: string,
		to: { exerciseId: number; submissionId: number }
	): Promise<void> {
		const block = this.#document().blocks.find(
			(candidate): candidate is FileBlock => candidate.type === 'file' && candidate.id === blockId
		);
		if (!block) return;
		const oldKey = fileKey(block.ref);
		const newRef = pin(block.ref, to.exerciseId, to.submissionId);
		const newKey = fileKey(newRef);
		if (newKey !== oldKey) {
			const duplicate = this.#document().blocks.some(
				(other) => other.type === 'file' && other.id !== blockId && fileKey(other.ref) === newKey
			);
			if (!duplicate) {
				block.ref = newRef;
				this.#markUnsaved();
				if (this.openKeys.delete(oldKey)) this.openKeys.add(newKey);
			}
		}
		await this.#cache.load(block.ref);
	}

	prefetch(refs: FileRef[]): void {
		this.#cache.prefetch(refs);
	}

	load(ref: FileRef): Promise<LoadedFile | null> {
		return this.#cache.load(ref);
	}

	prune(): void {
		this.#cache.prune();
	}

	dispose(): void {
		this.#cache.dispose();
	}

	#retainedKeys(): Set<string> {
		const keys = new SvelteSet(this.openKeys);
		for (const block of this.#document().blocks) {
			if (block.type === 'file') keys.add(fileKey(block.ref));
		}
		for (const key of Object.keys(this.#document().fileAnnotations)) keys.add(key);
		return keys;
	}

	#viewFor(key: string, ref: FileRef): { state: ReviewFileViewState; fileData: FileData | null } {
		const entry = this.cache.get(key);
		if (entry === undefined || entry === 'loading') return { state: 'loading', fileData: null };
		if (entry === 'error') return { state: 'error', fileData: null };
		const assignment = this.#tree.assignment(ref.weekId, ref.exerciseId);
		const metadata = {
			id: key,
			filename: entry.filename,
			folder: ref.module,
			assignmentName: assignment ? this.#tree.localizedName(assignment) : '',
			assignmentHtmlUrl: entry.submissionHtmlUrl,
			aplusFeedback: entry.aplusFeedback ?? '',
			submissionTags: entry.submissionTags,
			points: entry.grade,
			maxPoints: entry.maxPoints,
			weekId: ref.weekId,
			folderId: moduleNodeId(ref.weekId, ref.module),
			annotations: this.#document().fileAnnotations[key] ?? [],
			unchangedLines: entry.unchangedLines,
			matchesTemplate: entry.matchesTemplate
		};
		const fileData: FileData =
			entry.kind === 'image'
				? { ...metadata, kind: 'image', code: entry.code, image: entry.image }
				: entry.kind === 'download'
					? {
							...metadata,
							kind: 'download',
							code: entry.code,
							download: entry.download
						}
					: { ...metadata, kind: 'code', code: entry.code };
		return { state: 'ready', fileData };
	}
}
