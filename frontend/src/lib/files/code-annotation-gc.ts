import type { Editor } from '@tiptap/core';
import { annotationId, isEmptyAnnotation, type Annotation } from '$lib/annotations/annotations';
import { EmptyAnnotationGc } from './empty-annotation-gc';

type AnnotationGcOptions = {
	schedule: (task: () => void) => () => void;
	container: () => HTMLElement | undefined;
	annotations: () => Annotation[];
	annotatable: () => boolean;
	movingAnnotationId: () => string | null;
	selectedAnnotationId: () => string | null;
	setSelectedAnnotationId: (id: string | null) => void;
	editor: (id: string) => Editor | null;
	deleteAnnotation: (id: string) => void;
};

export class CodeAnnotationGc {
	readonly #gc = new EmptyAnnotationGc();
	readonly #options: AnnotationGcOptions;

	constructor(options: AnnotationGcOptions) {
		this.#options = options;
	}

	suppress(id: string): void {
		this.#gc.suppress(id);
	}

	release(id: string): void {
		this.#gc.release(id);
	}

	clear(id: string): void {
		this.#gc.clear(id);
	}

	releaseSuppression(id: string): void {
		if (this.#gc.isSuppressed(id)) this.#schedule(id, true);
	}

	setMenuOpen(id: string, open: boolean): void {
		this.#gc.setMenuOpen(id, open);
		if (!open) this.#schedule(id);
	}

	handleFocusOut(event: FocusEvent): void {
		const target = event.target as HTMLElement | null;
		const wrapper = target?.closest<HTMLElement>('.editor-wrapper');
		if (!wrapper) return;
		const related = event.relatedTarget as Node | null;
		if (related && wrapper.contains(related)) return;
		const id = wrapper.dataset.annotationId;
		if (
			!id ||
			this.#options.movingAnnotationId() === id ||
			this.#gc.isSuppressed(id) ||
			this.#gc.isMenuOpen(id)
		)
			return;
		this.#schedule(id);
	}

	dispose(): void {
		this.#gc.dispose();
	}

	#schedule(id: string, releaseSuppression = false): void {
		let cancel = () => {};
		cancel = this.#options.schedule(() => {
			this.#gc.untrack(cancel);
			if (this.#options.movingAnnotationId() === id || this.#gc.isMenuOpen(id)) return;
			if (releaseSuppression) this.#gc.release(id);
			if (this.#gc.isSuppressed(id)) return;
			const wrapper = this.#options
				.container()
				?.querySelector<HTMLElement>(`.editor-wrapper[data-annotation-id="${CSS.escape(id)}"]`);
			if (wrapper?.contains(wrapper.ownerDocument.activeElement)) return;
			if (this.#options.selectedAnnotationId() === id) {
				this.#options.setSelectedAnnotationId(null);
			}
			const annotation = this.#options
				.annotations()
				.find((candidate) => annotationId(candidate) === id);
			if (!this.#options.annotatable() || !annotation) return;
			const editor = this.#options.editor(id);
			if (editor ? editor.isEmpty : isEmptyAnnotation(annotation)) {
				this.#options.deleteAnnotation(id);
			}
		});
		this.#gc.track(cancel);
	}
}
