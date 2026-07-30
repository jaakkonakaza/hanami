type AnnotationEditorHandle = {
	readonly isEmpty: boolean;
	commands: {
		focus: (position: 'start' | 'end', options: { scrollIntoView: false }) => unknown;
	};
};

export class AnnotationEditorFocus {
	readonly #editors = new Map<string, () => AnnotationEditorHandle | null>();
	#pending: { id: string; position: 'start' | 'end' } | null = null;

	constructor(private readonly exists: (id: string) => boolean) {}

	focus(id: string, position: 'start' | 'end' = 'end'): void {
		if (!this.exists(id)) return;
		this.#pending = { id, position };
		this.#focusIfReady(id, position);
	}

	register(id: string, getEditor: (() => AnnotationEditorHandle | null) | null): void {
		if (getEditor) this.#editors.set(id, getEditor);
		else this.#editors.delete(id);
		if (this.#pending?.id === id) this.#focusIfReady(id, this.#pending.position);
	}

	editor(id: string): AnnotationEditorHandle | null {
		return this.#editors.get(id)?.() ?? null;
	}

	forget(id: string): void {
		this.#editors.delete(id);
		if (this.#pending?.id === id) this.#pending = null;
	}

	#focusIfReady(id: string, position: 'start' | 'end'): void {
		if (this.#pending?.id !== id || !this.exists(id)) return;
		const editor = this.editor(id);
		if (editor) {
			this.#pending = null;
			editor.commands.focus(position, { scrollIntoView: false });
		}
	}

	dispose(): void {
		this.#editors.clear();
		this.#pending = null;
	}
}

export class AnnotationRailEditorController {
	readonly #focus: AnnotationEditorFocus;
	readonly #timeouts = new Set<ReturnType<typeof setTimeout>>();

	constructor(exists: (id: string) => boolean) {
		this.#focus = new AnnotationEditorFocus(exists);
	}

	focus(id: string, position: 'start' | 'end' = 'end'): void {
		this.#focus.focus(id, position);
	}

	register(id: string, getEditor: (() => AnnotationEditorHandle | null) | null): void {
		this.#focus.register(id, getEditor);
	}

	forget(id: string): void {
		this.#focus.forget(id);
	}

	handleFocusOut(event: FocusEvent, id: string, isEmpty: () => boolean, remove: () => void): void {
		const current = event.currentTarget as HTMLElement;
		const related = event.relatedTarget as Node | null;
		if (related && current.contains(related)) return;
		const timeout = setTimeout(() => {
			this.#timeouts.delete(timeout);
			if (current.contains(current.ownerDocument.activeElement)) return;
			if (this.#focus.editor(id)?.isEmpty ?? isEmpty()) remove();
		}, 150);
		this.#timeouts.add(timeout);
	}

	dispose(): void {
		this.#focus.dispose();
		this.#timeouts.forEach(clearTimeout);
		this.#timeouts.clear();
	}
}
