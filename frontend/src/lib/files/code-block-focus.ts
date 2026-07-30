import type { Editor } from '@tiptap/core';

export class CodeBlockFocus {
	readonly #timeouts = new Set<ReturnType<typeof setTimeout>>();

	constructor(
		private readonly exists: (id: string) => boolean,
		private readonly editor: (id: string) => Editor | null,
		private readonly focused: (id: string) => void
	) {}

	focus(id: string, attempts = 40, position?: 'start' | 'end'): void {
		if (!this.exists(id)) return;
		const editor = this.editor(id);
		if (editor) {
			editor.commands.focus(position);
			this.focused(id);
			return;
		}
		if (attempts <= 0) return;
		const timeout = setTimeout(() => {
			this.#timeouts.delete(timeout);
			this.focus(id, attempts - 1, position);
		}, 25);
		this.#timeouts.add(timeout);
	}

	dispose(): void {
		this.#timeouts.forEach(clearTimeout);
		this.#timeouts.clear();
	}
}
