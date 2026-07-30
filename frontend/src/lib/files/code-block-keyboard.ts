import type { Editor } from '@tiptap/core';
import type { AnnotationRenderData } from './codeblock-annotation-geometry';

type CodeBlockKeyboardOptions = {
	codeElement: () => HTMLElement;
	containerElement: () => HTMLElement;
	wrapperElement: () => HTMLElement;
	annotations: () => AnnotationRenderData[];
	isAnnotationExternal: (id: string) => boolean;
	editor: (id: string) => Editor | null;
	activateEditor: (id: string, position: 'start' | 'end') => void;
	onExitTop: () => (() => void) | undefined;
	onExitBottom: () => (() => void) | undefined;
};

export class CodeBlockKeyboardNavigation {
	readonly #options: CodeBlockKeyboardOptions;

	constructor(options: CodeBlockKeyboardOptions) {
		this.#options = options;
	}

	focusAnnotation(id: string, position: 'start' | 'end'): void {
		const wrapper = this.#options
			.containerElement()
			.querySelector<HTMLElement>(`.editor-wrapper[data-annotation-id="${CSS.escape(id)}"]`);
		const markdown = wrapper?.querySelector<HTMLTextAreaElement>('textarea');
		if (markdown) {
			markdown.focus({ preventScroll: true });
			const offset = position === 'start' ? 0 : markdown.value.length;
			markdown.setSelectionRange(offset, offset);
			return;
		}
		const editor = this.#options.editor(id);
		if (!editor) {
			this.#options.activateEditor(id, position);
			return;
		}
		editor.view.focus();
		editor.commands.focus(position, { scrollIntoView: true });
	}

	focusCode(edge: 'first' | 'last'): void {
		const lines = this.#renderedLines();
		const line = edge === 'first' ? lines[0] : lines.at(-1);
		if (line) this.#moveCaretToElement(line, 'start');
	}

	handleCodeArrow(event: KeyboardEvent, editable: boolean): void {
		if (!editable || this.#hasModifier(event)) return;
		if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return;
		const line = this.#caretLineInCode();
		if (line === null) return;
		const templateControl = this.#templateControlFromCode(line, event.key);
		if (templateControl) {
			event.preventDefault();
			templateControl.focus({ preventScroll: true });
			return;
		}
		if (event.key === 'ArrowDown') {
			const targets = this.#editorsEndingOnLine(line);
			if (targets.length > 0) {
				event.preventDefault();
				this.focusAnnotation(targets[0].id, 'start');
			} else if (line === this.#renderedLineNumber('last') && this.#options.onExitBottom()) {
				event.preventDefault();
				this.#options.onExitBottom()?.();
			}
			return;
		}
		const targets = this.#editorsEndingOnLine(line - 1);
		if (targets.length > 0) {
			event.preventDefault();
			this.focusAnnotation(targets.at(-1)!.id, 'end');
		} else if (line === this.#renderedLineNumber('first') && this.#options.onExitTop()) {
			event.preventDefault();
			this.#options.onExitTop()?.();
		}
	}

	handleTemplateControlArrow(event: KeyboardEvent, editable: boolean): void {
		if (!editable || this.#hasModifier(event)) return;
		if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return;
		const control = (event.target as Element | null)?.closest<HTMLButtonElement>(
			'button[data-template-control]'
		);
		if (!control) return;

		const isGap = control.dataset.templateControl === 'gap';
		const line = Number(
			isGap
				? event.key === 'ArrowUp'
					? control.dataset.templateFirstLine
					: control.dataset.templateLastLine
				: event.key === 'ArrowDown'
					? control.dataset.templateFirstLine
					: control.dataset.templateStartLine
		);
		if (!Number.isFinite(line)) return;

		event.preventDefault();
		if (!isGap && event.key === 'ArrowUp') {
			const previousLine = this.#renderedLineBefore(line);
			if (previousLine !== null) this.#moveCaretToLine(previousLine, 'end');
			else this.#options.onExitTop()?.();
			return;
		}
		this.#moveCaretToLine(line, event.key === 'ArrowUp' ? 'end' : 'start');
	}

	handleEditorArrow(event: KeyboardEvent): void {
		if (event.defaultPrevented || this.#hasModifier(event)) return;
		if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') return;
		const target = event.target as HTMLElement | null;
		if (!target) return;
		const wrapper = target?.closest<HTMLElement>('.editor-wrapper');
		if (!wrapper) return;
		const annotation = this.#options
			.annotations()
			.find((candidate) => candidate.id === wrapper.dataset.annotationId);
		if (!annotation) return;
		const down = event.key === 'ArrowDown';
		if (!this.#atEditorBoundary(target, annotation.id, down)) return;

		const siblings = this.#editorsEndingOnLine(annotation.endLine);
		const index = siblings.findIndex((candidate) => candidate.id === annotation.id);
		if (down) {
			if (index < siblings.length - 1) {
				event.preventDefault();
				this.focusAnnotation(siblings[index + 1].id, 'start');
			} else {
				const nextLine = this.#renderedLineAfter(annotation.endLine);
				if (nextLine !== null) {
					event.preventDefault();
					this.#moveCaretToLine(nextLine, 'start');
				} else if (this.#options.onExitBottom()) {
					event.preventDefault();
					this.#options.onExitBottom()?.();
				}
			}
			return;
		}
		event.preventDefault();
		if (index > 0) this.focusAnnotation(siblings[index - 1].id, 'end');
		else this.#moveCaretToLine(annotation.endLine, 'end');
	}

	#editorsEndingOnLine(line: number): AnnotationRenderData[] {
		return this.#options
			.annotations()
			.filter(
				(annotation) =>
					annotation.endLine === line && !this.#options.isAnnotationExternal(annotation.id)
			);
	}

	#caretLineInCode(): number | null {
		const code = this.#options.codeElement();
		const selection = code.ownerDocument.getSelection();
		if (!selection || !selection.isCollapsed || selection.rangeCount === 0) return null;
		const node = selection.anchorNode;
		const element = node instanceof HTMLElement ? node : node?.parentElement;
		const line = element?.closest<HTMLElement>('.code-line');
		if (!line || !code.contains(line)) return null;
		return Number(line.dataset.line);
	}

	#moveCaretToLine(line: number, edge: 'start' | 'end'): void {
		const code = this.#options.codeElement();
		const lineElement = code.querySelector<HTMLElement>(`.code-line[data-line="${line}"]`);
		if (!lineElement) return;
		this.#moveCaretToElement(lineElement, edge);
	}

	#moveCaretToElement(lineElement: HTMLElement, edge: 'start' | 'end'): void {
		const code = this.#options.codeElement();
		const content = lineElement.querySelector<HTMLElement>('.code-content') ?? lineElement;
		const selection = code.ownerDocument.getSelection();
		if (!selection) return;
		this.#options.wrapperElement().focus({ preventScroll: true });
		const range = code.ownerDocument.createRange();
		range.selectNodeContents(content);
		range.collapse(edge === 'start');
		selection.removeAllRanges();
		selection.addRange(range);
	}

	#renderedLines(): HTMLElement[] {
		return Array.from(this.#options.codeElement().querySelectorAll<HTMLElement>('.code-line'));
	}

	#renderedLineNumber(edge: 'first' | 'last'): number | null {
		const lines = this.#renderedLines();
		const line = edge === 'first' ? lines[0] : lines.at(-1);
		return line ? Number(line.dataset.line) : null;
	}

	#renderedLineAfter(line: number): number | null {
		const next = this.#renderedLines().find((candidate) => Number(candidate.dataset.line) > line);
		return next ? Number(next.dataset.line) : null;
	}

	#renderedLineBefore(line: number): number | null {
		const previous = this.#renderedLines().findLast(
			(candidate) => Number(candidate.dataset.line) < line
		);
		return previous ? Number(previous.dataset.line) : null;
	}

	#templateControlFromCode(
		line: number,
		direction: 'ArrowDown' | 'ArrowUp'
	): HTMLButtonElement | null {
		const container = this.#options.containerElement();
		const gapLine = direction === 'ArrowDown' ? 'templateFirstLine' : 'templateLastLine';
		const gap = Array.from(
			container.querySelectorAll<HTMLButtonElement>('button[data-template-control="gap"]')
		).find((control) => Number(control.dataset[gapLine]) === line);
		if (gap) return gap;
		if (direction === 'ArrowDown') return null;
		return (
			Array.from(
				container.querySelectorAll<HTMLButtonElement>(
					'button[data-template-control="label"][aria-expanded="true"]'
				)
			).find((control) => Number(control.dataset.templateFirstLine) === line) ?? null
		);
	}

	#atEditorBoundary(target: HTMLElement, id: string, down: boolean): boolean {
		if (target instanceof HTMLTextAreaElement) {
			if (target.selectionStart !== target.selectionEnd) return false;
			return down ? target.selectionEnd === target.value.length : target.selectionStart === 0;
		}
		const editor = this.#options.editor(id);
		if (!editor || !editor.state.selection.empty) return false;
		const head = editor.state.selection.$head;
		const atBoundaryBlock = down
			? head.index(0) === editor.state.doc.childCount - 1
			: head.index(0) === 0;
		const atTextBoundary = down
			? head.parentOffset === head.parent.content.size
			: head.parentOffset === 0;
		return atBoundaryBlock && (atTextBoundary || editor.view.endOfTextblock(down ? 'down' : 'up'));
	}

	#hasModifier(event: KeyboardEvent): boolean {
		return event.altKey || event.metaKey || event.ctrlKey || event.shiftKey;
	}
}
