import type { Editor } from '@tiptap/core';

export class EditorLifecycle {
	#disposed = false;
	#layoutObserver: ResizeObserver | null = null;

	get disposed(): boolean {
		return this.#disposed;
	}

	observeLayout(elements: Array<HTMLElement | null>, update: () => void): void {
		this.#layoutObserver?.disconnect();
		this.#layoutObserver = new ResizeObserver(update);
		for (const element of elements) {
			if (element) this.#layoutObserver.observe(element);
		}
	}

	destroy(editor: Editor | null): void {
		this.#disposed = true;
		this.#layoutObserver?.disconnect();
		this.#layoutObserver = null;
		editor?.destroy();
	}
}
