import type { SourceRegion } from '$lib/annotations/annotations';

type SelectionEventsOptions = {
	codeElement: () => HTMLElement | undefined;
	annotatable: () => boolean;
	editable: () => boolean;
	coarsePointer: () => boolean;
	moving: () => boolean;
	createFromPointer: () => boolean;
	selection: () => SourceRegion | null;
	readSelection: () => void;
	clearSelection: () => void;
	setActionsVisible: (visible: boolean) => void;
	createAnnotation: () => void;
	deleteEmptyAnnotations: () => void;
	scheduleAfterSelection: (task: () => void) => void;
};

export class CodeBlockSelectionEvents {
	readonly #options: SelectionEventsOptions;
	#pointerDocument: Document | null = null;

	constructor(options: SelectionEventsOptions) {
		this.#options = options;
	}

	observeSelection(): () => void {
		if (!this.#options.annotatable()) return () => {};
		const code = this.#options.codeElement();
		const document = code?.ownerDocument ?? window.document;
		let debounce: ReturnType<typeof setTimeout> | undefined;
		const handleSelectionChange = () => {
			clearTimeout(debounce);
			debounce = setTimeout(
				() => {
					const selection = document.getSelection();
					const insideCode =
						selection &&
						selection.rangeCount > 0 &&
						!selection.isCollapsed &&
						code?.contains(selection.anchorNode) &&
						code.contains(selection.focusNode);
					if (!insideCode) {
						this.#options.clearSelection();
						this.#options.setActionsVisible(this.#options.moving());
						return;
					}
					if (!this.#options.coarsePointer()) return;
					this.#options.readSelection();
					if (this.#options.selection()) this.#options.setActionsVisible(true);
				},
				this.#options.coarsePointer() ? 250 : 0
			);
		};
		document.addEventListener('selectionchange', handleSelectionChange);
		return () => {
			clearTimeout(debounce);
			document.removeEventListener('selectionchange', handleSelectionChange);
		};
	}

	beginPointerSelection(): void {
		if (!this.#options.annotatable()) return;
		this.#options.deleteEmptyAnnotations();
		if (!this.#options.editable()) return;
		this.#pointerDocument = this.#options.codeElement()?.ownerDocument ?? window.document;
		this.#pointerDocument.addEventListener('mouseup', this.#finishPointerSelection, { once: true });
	}

	handleKeyup(event: KeyboardEvent): void {
		if (!this.#options.editable() || event.key === 'Enter' || event.key === 'Escape') return;
		this.#options.readSelection();
		if (this.#options.selection()) this.#options.setActionsVisible(true);
	}

	dispose(): void {
		this.#pointerDocument?.removeEventListener('mouseup', this.#finishPointerSelection);
		this.#pointerDocument = null;
	}

	#finishPointerSelection = (): void => {
		this.#pointerDocument = null;
		if (!this.#options.editable()) return;
		this.#options.readSelection();
		if (this.#options.moving()) {
			this.#options.setActionsVisible(true);
			return;
		}
		if (!this.#options.createFromPointer()) {
			this.#options.setActionsVisible(this.#options.selection() !== null);
			return;
		}
		this.#options.scheduleAfterSelection(this.#options.createAnnotation);
	};
}
