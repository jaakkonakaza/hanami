import { untrack } from 'svelte';
import { SvelteSet } from 'svelte/reactivity';
import type { Annotation, Block, CommentBlock, Document, FileBlock } from '$lib/documents/schema';
import type { AnnotationTone } from '$lib/annotations/models';
import type { FileTreeItem, TreeViewMode } from '$lib/submissions/model/file-tree';
import type { Week } from '$lib/course/model/progress';
import { SaveStatusState } from '$lib/stores/save-status.svelte';
import { type FocusInfo, type HistoryTarget } from './history.svelte';
import type { FileLocator, FileRef } from '$lib/submissions/model/file-ref';
import type { LoadedFile, LoadFilesFn } from './review-files';
import { openStates } from './review-projections';
import { ReviewPersistence, type SaveDocumentFn } from './review-persistence.svelte';
import type { VersionOption } from './review-versions';
import { ReviewTreeState } from './review-tree-state.svelte';
import { ReviewFileState, type FileBlockView, type OpenFileView } from './review-file-state.svelte';
import { ReviewDocumentState } from './review-document-state.svelte';

export type { SaveDocumentFn } from './review-persistence.svelte';

export type { VersionOption } from './review-versions';

export type ReviewStateOptions = {
	courseId: number;
	studentId: string;
	lang: string;
	document: Document;
	documentId: string | null;
	updatedAtMillis?: number | null;
	openSource?: 'keys' | 'blocks';
	onDocumentCreated?: (id: string) => void;
	loadFiles: LoadFilesFn;
	initialFiles?: LoadedFile[];
	deferInitialFilePrefetch?: boolean;
	fileCacheMaxBytes?: number;
	initialTreeView?: TreeViewMode;
	saveDocument: SaveDocumentFn;
	saveStatus?: SaveStatusState;
};

export type { FileBlockView, OpenFileView } from './review-file-state.svelte';

export class ReviewState {
	readonly courseId: number;
	readonly studentId: string;
	readonly lang: string;
	readonly openSource: 'keys' | 'blocks';

	readonly saveStatus: SaveStatusState;
	readonly #files: ReviewFileState;
	readonly #persistence: ReviewPersistence;
	readonly #document: ReviewDocumentState;
	readonly #treeState: ReviewTreeState;

	constructor(opts: ReviewStateOptions) {
		this.courseId = opts.courseId;
		this.studentId = opts.studentId;
		this.lang = opts.lang;
		this.openSource = opts.openSource ?? 'keys';
		this.#treeState = new ReviewTreeState(opts.lang, opts.initialTreeView ?? 'module');
		this.saveStatus = opts.saveStatus ?? new SaveStatusState();
		this.#document = new ReviewDocumentState(
			opts.document,
			() => this.markUnsaved(),
			(refs) => this.prefetch(refs)
		);
		this.#persistence = new ReviewPersistence({
			courseId: this.courseId,
			studentId: this.studentId,
			documentId: opts.documentId,
			updatedAtMillis: opts.updatedAtMillis ?? null,
			document: () => this.doc,
			saveStatus: this.saveStatus,
			saveDocument: opts.saveDocument,
			onDocumentCreated: opts.onDocumentCreated
		});
		this.#files = new ReviewFileState({
			courseId: this.courseId,
			openSource: this.openSource,
			document: () => this.doc,
			tree: this.#treeState,
			loadFiles: opts.loadFiles,
			initialFiles: opts.initialFiles ?? [],
			deferInitialPrefetch: opts.deferInitialFilePrefetch ?? false,
			cacheMaxBytes: opts.fileCacheMaxBytes,
			markUnsaved: () => this.markUnsaved(),
			addFileBlock: (ref) => this.addFileBlock(ref),
			removeFileBlock: (blockId) => this.removeFileBlock(blockId)
		});
	}

	resolveInitialFiles(files: LoadedFile[]): void {
		this.#files.resolveInitialFiles(files);
	}

	get doc(): Document {
		return this.#document.doc;
	}

	get history() {
		return this.#document.history;
	}

	get openKeys(): SvelteSet<string> {
		return this.#files.openKeys;
	}

	get cache() {
		return this.#files.cache;
	}

	get tree(): FileTreeItem[] {
		return this.#treeState.tree;
	}

	get treeLoaded(): boolean {
		return this.#treeState.loaded;
	}

	get treeView(): TreeViewMode {
		return this.#treeState.view;
	}

	get weeks(): Week[] {
		return this.#treeState.weeks;
	}

	get expandedIds(): SvelteSet<string> {
		return this.#treeState.expandedIds;
	}

	get blocks(): Block[] {
		return this.doc.blocks;
	}

	get documentId(): string | null {
		return this.#persistence.documentId;
	}

	get updatedAtMillis(): number | null {
		return this.#persistence.updatedAtMillis;
	}

	get conflicted(): boolean {
		return this.#persistence.conflicted;
	}

	get commentCounts(): Map<string, number> {
		return this.#document.commentCounts;
	}

	get assignmentCommentCounts(): Map<string, number> {
		return this.#document.assignmentCommentCounts;
	}

	treeOrderIndex(baseId: string): number {
		return this.#treeState.orderIndex(baseId);
	}

	get openStates(): Map<string, 'closed' | 'loading' | 'open' | 'partial'> {
		return openStates(this.tree, this.#files.openSet, this.cache);
	}

	get orphanedAnnotationKeys(): string[] {
		return this.#document.orphanedAnnotationKeys;
	}

	annotationCount(key: string): number {
		return this.#document.annotationCount(key);
	}

	categoryAnnotationCount(key: string, activeCategoryId: string | null): number {
		return this.#document.categoryAnnotationCount(key, activeCategoryId);
	}

	get totalCommentCount(): number {
		return this.#document.totalCommentCount;
	}

	get fileBlockCount(): number {
		return this.#document.fileBlockCount;
	}

	deleteAnnotationsFor(key: string): void {
		this.#document.deleteAnnotations(key);
		this.#files.prune();
	}

	get fileBlockViews(): FileBlockView[] {
		return this.#files.fileBlockViews;
	}

	get openFileViews(): OpenFileView[] {
		return this.#files.openFileViews;
	}

	get hideTemplateFiles(): boolean {
		return this.#files.hideTemplateFiles;
	}
	set hideTemplateFiles(value: boolean) {
		this.#files.hideTemplateFiles = value;
	}

	get visibleOpenFileViews(): OpenFileView[] {
		return this.#files.visibleOpenFileViews;
	}

	get hiddenTemplateFileCount(): number {
		return this.#files.hiddenTemplateFileCount;
	}

	get templateMatchCount(): number {
		return this.#files.templateMatchCount;
	}

	setTree(weeks: Week[], pointsLoaded: boolean): void {
		this.#treeState.setWeeks(weeks, pointsLoaded);
		this.#files.prefetchInitialDocumentFiles();
	}

	setTreeView(view: TreeViewMode): void {
		this.#treeState.setView(view);
	}

	seedExpansionFromBlocks(): void {
		this.#treeState.seedExpansion(this.doc.blocks);
	}

	toggleFolder(id: string): void {
		this.#treeState.toggleFolder(id);
	}

	async openAll(folderId: string): Promise<void> {
		await this.#treeState.openAll(folderId, (targets) => this.#files.openMany(targets));
	}

	closeAll(folderId: string): void {
		for (const key of this.#treeState.keysInFolder(folderId, this.#files.openSet))
			this.closeFile(key);
	}

	resolveLocator(locator: FileLocator): FileRef | null {
		return this.#treeState.resolve(locator);
	}

	versionsFor(base: { weekId: number; module: string; filename: string }): VersionOption[] {
		return this.#treeState.versions(this.doc, base);
	}

	async openFile(target: FileLocator | FileRef | string): Promise<string | null> {
		return this.#files.open(target);
	}

	closeFile(key: string): void {
		this.#files.close(key);
	}

	async switchOpenVersion(
		key: string,
		to: { exerciseId: number; submissionId: number }
	): Promise<string | null> {
		return this.#files.switchOpenVersion(key, to);
	}

	prefetch(refs: FileRef[]): void {
		this.#files.prefetch(refs);
	}

	async loadFile(ref: FileRef): Promise<LoadedFile | null> {
		return this.#files.load(ref);
	}

	addFileBlock(ref: FileRef, index?: number): FileBlock | null {
		return this.#document.addFile(ref, index);
	}

	removeFileBlock(blockId: string, opts?: { deleteAnnotations?: boolean }): void {
		this.#document.removeFile(blockId, opts?.deleteAnnotations === true);
	}

	async switchVersion(
		blockId: string,
		to: { exerciseId: number; submissionId: number }
	): Promise<void> {
		await this.#files.switchBlockVersion(blockId, to);
	}

	addCommentBlock(
		index?: number,
		init?: Partial<Pick<CommentBlock, 'content' | 'staffOnly'>>
	): CommentBlock {
		return this.#document.addComment(index, init);
	}

	updateCommentBlock(id: string, content: string): void {
		this.#document.updateComment(id, content);
	}

	setCommentBlockStaffOnly(id: string, staffOnly: boolean): void {
		this.#document.setCommentStaffOnly(id, staffOnly);
	}

	removeCommentBlock(id: string): void {
		this.#document.removeComment(id);
	}

	moveBlock(blockId: string, toIndex: number): void {
		this.#document.moveBlock(blockId, toIndex);
	}

	undo(): { focus: FocusInfo; target: HistoryTarget } | null {
		return this.#document.undo();
	}

	redo(): { focus: FocusInfo; target: HistoryTarget } | null {
		return this.#document.redo();
	}

	annotationsFor(key: string): Annotation[] {
		return this.#document.annotationsFor(key);
	}

	setAnnotationsFor(key: string, value: Annotation[]): void {
		this.#document.setAnnotations(key, value);
	}

	annotationsChanged(key: string): void {
		this.#document.annotationsChanged(key);
	}

	setAnnotationContent(key: string, id: string, html: string): void {
		this.#document.setAnnotationContent(key, id, html);
	}

	setAnnotationStaffOnly(key: string, id: string, staffOnly: boolean): void {
		this.#document.setAnnotationStaffOnly(key, id, staffOnly);
	}

	setAnnotationTone(key: string, id: string, tone: AnnotationTone): void {
		this.#document.setAnnotationTone(key, id, tone);
	}

	get title(): string {
		return this.#document.title;
	}
	set title(value: string) {
		this.#document.title = value;
	}

	get sharedWithStudent(): boolean {
		return this.#document.sharedWithStudent;
	}
	set sharedWithStudent(value: boolean) {
		this.#document.sharedWithStudent = value;
	}

	restoreSharedWithStudent(value: boolean): void {
		this.#document.restoreSharedWithStudent(value);
	}

	replaceDocument(document: Document): void {
		this.#document.replace(document);
		this.#files.prune();
	}

	markUnsaved(): void {
		this.#persistence.markUnsaved();
	}

	save(): Promise<boolean> {
		return this.#persistence.save();
	}

	dispose(): void {
		this.#files.dispose();
		this.#persistence.dispose();
		this.#document.dispose();
	}

	acceptRevision(updatedAtMillis: number): void {
		this.#persistence.acceptRevision(updatedAtMillis);
	}

	markConflict(): void {
		this.#persistence.markConflict();
	}

	attach(): void {
		this.#persistence.attach(
			() => this.#document.fingerprint(),
			() =>
				untrack(() => {
					this.#document.syncAnnotations();
					this.markUnsaved();
					this.history.scheduleCapture();
				})
		);
	}
}
