import {
	annotationId,
	setContentFromHtml,
	setStaffOnly,
	setTone
} from '$lib/annotations/annotations';
import type { AnnotationTone } from '$lib/annotations/models';
import type { Annotation, Document, FileBlock } from '$lib/documents/schema';
import { generatedId } from '$lib/utils/generated-id';
import { fileKey, type FileRef } from '$lib/submissions/model/file-ref';
import { countNonEmptyAnnotations, parseFileKeySafely } from './review-document';

export class ReviewAnnotationState {
	readonly #document: () => Document;
	readonly #markUnsaved: () => void;
	readonly #autoBlockIds = new Map<string, string>();
	readonly #lastNonEmpty = new Map<string, number>();
	readonly #pending = new Map<string, Annotation[]>();

	constructor(document: () => Document, markUnsaved: () => void) {
		this.#document = document;
		this.#markUnsaved = markUnsaved;
		this.resetCounts();
	}

	delete(key: string): void {
		this.#pending.delete(key);
		const document = this.#document();
		if (!(key in document.fileAnnotations)) return;
		delete document.fileAnnotations[key];
		this.#lastNonEmpty.delete(key);
		this.#markUnsaved();
	}

	forFile(key: string): Annotation[] {
		const annotations = this.#document().fileAnnotations[key];
		if (annotations) return annotations;
		const pending = this.#pending.get(key);
		if (pending) return pending;
		const created: Annotation[] = [];
		this.#pending.set(key, created);
		return created;
	}

	changed(key: string): void {
		const document = this.#document();
		const pending = this.#pending.get(key);
		if (!(key in document.fileAnnotations) && pending) {
			document.fileAnnotations[key] = pending;
			this.#pending.delete(key);
		}
		this.#markUnsaved();
		this.sync(key);
	}

	setForFile(key: string, annotations: Annotation[]): void {
		this.#pending.delete(key);
		const document = this.#document();
		if (document.fileAnnotations[key] !== annotations) {
			document.fileAnnotations[key] = annotations;
			this.#markUnsaved();
		}
		this.sync(key);
	}

	setContent(key: string, id: string, html: string): void {
		const annotation = this.#find(key, id);
		if (annotation) setContentFromHtml(annotation, html);
	}

	setStaffOnly(key: string, id: string, staffOnly: boolean): void {
		const annotation = this.#find(key, id);
		if (annotation) setStaffOnly(annotation, staffOnly);
	}

	setTone(key: string, id: string, tone: AnnotationTone): void {
		const annotation = this.#find(key, id);
		if (annotation) setTone(annotation, tone);
	}

	removeFileBlock(blockId: string, ref: FileRef, deleteAnnotations: boolean): void {
		for (const [key, autoBlockId] of this.#autoBlockIds) {
			if (autoBlockId === blockId) this.#autoBlockIds.delete(key);
		}
		if (!deleteAnnotations) return;
		const key = fileKey(ref);
		this.#pending.delete(key);
		delete this.#document().fileAnnotations[key];
		this.#lastNonEmpty.delete(key);
	}

	snapshotAutoBlockIds(): [string, string][] {
		return [...this.#autoBlockIds];
	}

	restoreAutoBlockIds(entries: [string, string][]): void {
		this.#autoBlockIds.clear();
		for (const [key, id] of entries) this.#autoBlockIds.set(key, id);
	}

	clearAutoBlockIds(): void {
		this.#autoBlockIds.clear();
	}

	resetCounts(): void {
		this.#pending.clear();
		this.#lastNonEmpty.clear();
		for (const [key, annotations] of Object.entries(this.#document().fileAnnotations)) {
			this.#lastNonEmpty.set(key, countNonEmptyAnnotations(annotations));
		}
	}

	syncAll(): void {
		const keys = new Set([
			...Object.keys(this.#document().fileAnnotations),
			...this.#lastNonEmpty.keys()
		]);
		for (const key of keys) this.sync(key);
	}

	private sync(key: string): void {
		const document = this.#document();
		const nonEmpty = countNonEmptyAnnotations(document.fileAnnotations[key]);
		const previous = this.#lastNonEmpty.get(key) ?? 0;
		if (nonEmpty > 0 && previous === 0) {
			const hasBlock = document.blocks.some(
				(block) => block.type === 'file' && fileKey(block.ref) === key
			);
			if (!hasBlock) {
				const ref = parseFileKeySafely(key);
				if (ref) {
					const block: FileBlock = { type: 'file', id: generatedId(), ref };
					document.blocks.push(block);
					this.#autoBlockIds.set(key, block.id);
					this.#markUnsaved();
				}
			}
		} else if (nonEmpty === 0 && previous > 0) {
			const autoBlockId = this.#autoBlockIds.get(key);
			if (autoBlockId !== undefined) {
				const index = document.blocks.findIndex((block) => block.id === autoBlockId);
				if (index !== -1) {
					document.blocks.splice(index, 1);
					this.#markUnsaved();
				}
				this.#autoBlockIds.delete(key);
			}
		}
		this.#lastNonEmpty.set(key, nonEmpty);
	}

	#find(key: string, id: string): Annotation | undefined {
		return this.#document().fileAnnotations[key]?.find(
			(annotation) => annotationId(annotation) === id
		);
	}
}
