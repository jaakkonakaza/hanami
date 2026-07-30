import type { Editor } from '@tiptap/core';
import { htmlToMarkdown, markdownToHtml } from '$lib/utils/markdown';

export class EditorContentState {
	readonly #content: () => string;
	readonly #onChange: (content: string) => void;
	#markdownSourceHtml: string | null = null;
	#lastSynchronizedContent: string | null = null;
	#syncRetry: ReturnType<typeof setTimeout> | undefined;

	markdown = $state('');

	constructor(content: () => string, onChange: (content: string) => void) {
		this.#content = content;
		this.#onChange = onChange;
	}

	initialHtml(normalized?: string): string {
		const content = this.#content();
		this.#lastSynchronizedContent = content;
		return normalized ?? content;
	}

	updateMarkdown(value: string): void {
		this.markdown = value;
		this.#markdownSourceHtml = value === '' ? '' : markdownToHtml(value);
		this.#onChange(this.#markdownSourceHtml);
	}

	synchronize(editor: Editor | null, markdownMode: boolean): void {
		const content = this.#content();
		if (markdownMode && content !== this.#markdownSourceHtml) {
			this.markdown = htmlToMarkdown(content);
			this.#markdownSourceHtml = content;
		}
		if (editor) this.#synchronizeEditor(editor);
	}

	recordEditorUpdate(editor: Editor): void {
		this.#lastSynchronizedContent = editor.getHTML();
		this.#onChange(this.#lastSynchronizedContent);
	}

	dispose(): void {
		clearTimeout(this.#syncRetry);
	}

	#synchronizeEditor(editor: Editor): void {
		clearTimeout(this.#syncRetry);
		const content = this.#content();
		if (content === this.#lastSynchronizedContent) return;
		if (editor.view.composing) {
			this.#syncRetry = setTimeout(() => this.#synchronizeEditor(editor), 100);
			return;
		}
		this.#lastSynchronizedContent = content;
		editor.commands.setContent(content, { emitUpdate: false });
	}
}
