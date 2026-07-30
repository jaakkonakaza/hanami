import type { Annotation, Block, CommentBlock, Document, FileBlock } from '$lib/documents/schema';
import { categoryId, isEmptyAnnotation } from '$lib/annotations/annotations';
import type { AnnotationTone } from '$lib/annotations/models';
import { fileKey, type FileRef } from '$lib/submissions/model/file-ref';
import {
	ReviewHistory,
	type FocusInfo,
	type HistoryDoc,
	type HistoryTarget,
	type RestoreResult
} from './history.svelte';
import { ReviewAnnotationState } from './review-annotation-state';
import { ReviewDocumentMutations } from './review-document-mutations';
import {
	countNonEmptyAnnotations,
	nonEmptyAnnotationEntries,
	reviewDocumentFingerprint
} from './review-document';
import {
	annotationCountsBy,
	assignmentCommentCountIds,
	commentCountIds,
	orphanedAnnotationKeys
} from './review-projections';

export class ReviewDocumentState {
	doc = $state<Document>({
		studentId: '',
		title: '',
		blocks: [],
		fileAnnotations: {}
	});
	readonly history = new ReviewHistory();

	readonly #changed: () => void;
	readonly #prefetch: (refs: FileRef[]) => void;
	readonly #mutations: ReviewDocumentMutations;
	readonly #annotations: ReviewAnnotationState;

	constructor(document: Document, changed: () => void, prefetch: (refs: FileRef[]) => void) {
		this.doc = document;
		this.#changed = changed;
		this.#prefetch = prefetch;
		this.#mutations = new ReviewDocumentMutations(
			() => this.doc,
			() => this.#changed()
		);
		this.#annotations = new ReviewAnnotationState(
			() => this.doc,
			() => this.#changed()
		);
		this.history.init(() => this.#historySnapshot());
	}

	get commentCounts(): Map<string, number> {
		return annotationCountsBy(this.doc.fileAnnotations, commentCountIds);
	}

	get assignmentCommentCounts(): Map<string, number> {
		return annotationCountsBy(this.doc.fileAnnotations, assignmentCommentCountIds);
	}

	get orphanedAnnotationKeys(): string[] {
		return orphanedAnnotationKeys(this.doc);
	}

	get totalCommentCount(): number {
		return Object.values(this.doc.fileAnnotations).reduce(
			(total, annotations) => total + countNonEmptyAnnotations(annotations),
			0
		);
	}

	get fileBlockCount(): number {
		return this.doc.blocks.filter((block) => block.type === 'file').length;
	}

	annotationCount(key: string): number {
		return countNonEmptyAnnotations(this.doc.fileAnnotations[key]);
	}

	categoryAnnotationCount(key: string, activeCategoryId: string | null): number {
		return (this.doc.fileAnnotations[key] ?? []).filter(
			(annotation) =>
				!isEmptyAnnotation(annotation) &&
				(activeCategoryId === null || categoryId(annotation) === activeCategoryId)
		).length;
	}

	deleteAnnotations(key: string): void {
		this.#annotations.delete(key);
	}

	addFile(ref: FileRef, index?: number): FileBlock | null {
		return this.#mutations.addFile(ref, index);
	}

	removeFile(blockId: string, deleteAnnotations: boolean): void {
		const block = this.#mutations.removeFile(blockId);
		if (block) this.#annotations.removeFileBlock(blockId, block.ref, deleteAnnotations);
	}

	addComment(
		index?: number,
		initial?: Partial<Pick<CommentBlock, 'content' | 'staffOnly'>>
	): CommentBlock {
		return this.#mutations.addComment(index, initial);
	}

	updateComment(id: string, content: string): void {
		this.#mutations.updateComment(id, content);
	}

	setCommentStaffOnly(id: string, staffOnly: boolean): void {
		this.#mutations.setCommentStaffOnly(id, staffOnly);
	}

	removeComment(id: string): void {
		this.#mutations.removeComment(id);
	}

	moveBlock(blockId: string, toIndex: number): void {
		this.#mutations.move(blockId, toIndex);
	}

	undo(): { focus: FocusInfo; target: HistoryTarget } | null {
		return this.#restore(this.history.undo());
	}

	redo(): { focus: FocusInfo; target: HistoryTarget } | null {
		return this.#restore(this.history.redo());
	}

	annotationsFor(key: string): Annotation[] {
		return this.#annotations.forFile(key);
	}

	setAnnotations(key: string, annotations: Annotation[]): void {
		this.#annotations.setForFile(key, annotations);
	}

	annotationsChanged(key: string): void {
		this.#annotations.changed(key);
	}

	setAnnotationContent(key: string, id: string, html: string): void {
		this.#annotations.setContent(key, id, html);
	}

	setAnnotationStaffOnly(key: string, id: string, staffOnly: boolean): void {
		this.#annotations.setStaffOnly(key, id, staffOnly);
	}

	setAnnotationTone(key: string, id: string, tone: AnnotationTone): void {
		this.#annotations.setTone(key, id, tone);
	}

	get title(): string {
		return this.doc.title;
	}

	set title(value: string) {
		if (this.doc.title === value) return;
		this.doc.title = value;
		this.#changed();
	}

	get sharedWithStudent(): boolean {
		return this.doc.sharedWithStudent ?? false;
	}

	set sharedWithStudent(value: boolean) {
		if ((this.doc.sharedWithStudent ?? false) === value) return;
		this.doc.sharedWithStudent = value;
		this.#changed();
	}

	restoreSharedWithStudent(value: boolean): void {
		this.doc.sharedWithStudent = value;
	}

	replace(document: Document): void {
		const replacement = structuredClone(document);
		this.doc.title = replacement.title;
		if (replacement.sharedWithStudent === undefined) delete this.doc.sharedWithStudent;
		else this.doc.sharedWithStudent = replacement.sharedWithStudent;
		this.#replaceBody(replacement.blocks, replacement.fileAnnotations);
		this.#annotations.clearAutoBlockIds();
		this.history.breakCoalescing();
		this.#changed();
	}

	syncAnnotations(): void {
		this.#annotations.syncAll();
	}

	fingerprint(): string {
		return reviewDocumentFingerprint(this.doc);
	}

	dispose(): void {
		this.history.dispose();
	}

	#restore(result: RestoreResult | null): { focus: FocusInfo; target: HistoryTarget } | null {
		if (!result) return null;
		const restored = structuredClone(result.doc);
		this.#replaceBody(restored.blocks, restored.fileAnnotations);
		this.#annotations.restoreAutoBlockIds(restored.autoBlockIds ?? []);
		this.history.markRestored(result.doc, JSON.stringify(result.doc), result.focus);
		this.#changed();
		return { focus: result.focus, target: result.target };
	}

	#replaceBody(blocks: Block[], fileAnnotations: Record<string, Annotation[]>): void {
		this.doc.blocks = blocks;
		this.doc.fileAnnotations = fileAnnotations;
		for (const block of blocks) {
			if (block.type === 'file') this.doc.fileAnnotations[fileKey(block.ref)] ??= [];
		}
		this.#annotations.resetCounts();
		this.#prefetch(
			blocks.filter((block): block is FileBlock => block.type === 'file').map((block) => block.ref)
		);
	}

	#historySnapshot(): HistoryDoc {
		const snapshot = $state.snapshot(this.doc) as Document;
		return {
			blocks: snapshot.blocks,
			fileAnnotations: nonEmptyAnnotationEntries(snapshot.fileAnnotations),
			autoBlockIds: this.#annotations.snapshotAutoBlockIds()
		};
	}
}
