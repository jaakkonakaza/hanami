import type { Editor } from '@tiptap/core';

export class CodeAnnotationEditorRegistry {
	readonly #editors = new Map<string, () => Editor | null>();

	register(id: string, editor: () => Editor | null): void {
		this.#editors.set(id, editor);
	}

	unregister(id: string): void {
		this.#editors.delete(id);
	}

	get(id: string): Editor | null {
		return this.#editors.get(id)?.() ?? null;
	}

	append(id: string, html: string): boolean {
		const editor = this.get(id);
		if (!editor) return false;
		editor.commands.focus('end');
		editor.commands.insertContent(html);
		return true;
	}
}
