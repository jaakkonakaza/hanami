import { InputRule, mergeAttributes, Node, PasteRule, type NodeViewRenderer } from '@tiptap/core';
import type { NodeType } from '@tiptap/pm/model';
import { NodeSelection, Selection } from '@tiptap/pm/state';
import {
	findMathSyntax,
	normalizeMathLatex,
	type MathDisplay,
	type MathSyntaxMatch
} from '$lib/utils/math';
import { renderMathHtml } from '$lib/utils/render-math';

type MathOptions = {
	sourceLabel: string;
};

function isStandaloneBlock(value: string, match: MathSyntaxMatch): boolean {
	return match.display === 'block' && match.index === 0 && match.raw.length === value.length;
}

function mathRuleMatches(value: string, display: MathDisplay): MathSyntaxMatch[] {
	const matches = findMathSyntax(value);
	if (display === 'block') return matches.filter((match) => isStandaloneBlock(value, match));
	return matches.filter((match) => !isStandaloneBlock(value, match));
}

function mathInputRule(type: NodeType, display: MathDisplay): InputRule {
	return new InputRule({
		find: (value) => {
			const match = mathRuleMatches(value, display).at(-1);
			if (!match || match.index + match.raw.length !== value.length) return null;
			return {
				index: match.index,
				text: match.raw,
				data: { latex: normalizeMathLatex(match.latex, display) }
			};
		},
		handler: ({ state, range, match }) => {
			const latex = match.data?.latex;
			if (typeof latex !== 'string') return null;
			if (display === 'inline') {
				state.tr.replaceWith(range.from, range.to, type.create({ latex })).scrollIntoView();
				return undefined;
			}
			const $from = state.doc.resolve(range.from);
			if (!$from.parent.isTextblock) return null;
			state.tr.replaceWith($from.before(), $from.after(), type.create({ latex })).scrollIntoView();
			return undefined;
		}
	});
}

function mathPasteRule(type: NodeType, display: MathDisplay): PasteRule {
	return new PasteRule({
		find: (value) =>
			mathRuleMatches(value, display).map((match) => ({
				index: match.index,
				text: match.raw,
				data: { latex: normalizeMathLatex(match.latex, display) }
			})),
		handler: ({ state, range, match }) => {
			const latex = match.data?.latex;
			if (typeof latex !== 'string') return null;
			if (display === 'inline') {
				state.tr.replaceWith(range.from, range.to, type.create({ latex }));
				return undefined;
			}
			const $from = state.doc.resolve(range.from);
			if (!$from.parent.isTextblock) return null;
			state.tr.replaceWith($from.before(), $from.after(), type.create({ latex }));
			return undefined;
		}
	});
}

function mathNodeView(display: MathDisplay, sourceLabel: string): NodeViewRenderer {
	return ({ node, view, getPos }) => {
		let currentNode = node;
		let editing = false;
		const dom = document.createElement(display === 'block' ? 'div' : 'span');

		const render = () => {
			const rendered = document.createElement('template');
			rendered.innerHTML = renderMathHtml(currentNode.attrs.latex, display);
			const source = rendered.content.firstElementChild;
			if (!source) return;
			dom.replaceChildren(...source.childNodes);
			for (const attribute of source.attributes) dom.setAttribute(attribute.name, attribute.value);
			dom.contentEditable = 'false';
		};

		const moveCaretOutside = (direction: -1 | 1) => {
			const position = getPos();
			if (position === undefined) return;
			const transaction = view.state.tr;
			if (currentNode.attrs.latex.trim()) {
				const target = direction < 0 ? position : position + currentNode.nodeSize;
				transaction.setSelection(Selection.near(transaction.doc.resolve(target), direction));
			} else {
				transaction.delete(position, position + currentNode.nodeSize);
				transaction.setSelection(Selection.near(transaction.doc.resolve(position), direction));
			}
			view.dispatch(transaction);
			view.focus();
		};

		const removeEmptyNode = () => {
			const position = getPos();
			if (position === undefined || currentNode.attrs.latex.trim()) return false;
			view.dispatch(view.state.tr.delete(position, position + currentNode.nodeSize));
			return true;
		};

		const showSource = () => {
			if (editing) return;
			editing = true;
			dom.className = `hanami-math hanami-math-${display} hanami-math-editing`;
			dom.removeAttribute('role');
			dom.removeAttribute('aria-label');

			const delimiter = display === 'block' ? '$$' : '$';
			const start = document.createElement('span');
			start.textContent = delimiter;
			start.ariaHidden = 'true';
			const input = document.createElement('input');
			input.type = 'text';
			input.value = currentNode.attrs.latex;
			input.placeholder = 'x^2';
			input.ariaLabel = sourceLabel;
			input.spellcheck = false;
			input.autocomplete = 'off';
			const end = start.cloneNode(true) as HTMLSpanElement;

			const resize = () => {
				input.style.width = `${Math.max(3, input.value.length + 1)}ch`;
			};
			input.addEventListener('input', () => {
				resize();
				const position = getPos();
				if (position === undefined) return;
				const latex = normalizeMathLatex(input.value, display);
				currentNode = currentNode.type.create({ ...currentNode.attrs, latex });
				view.dispatch(
					view.state.tr.setNodeMarkup(position, undefined, { ...currentNode.attrs, latex })
				);
			});
			input.addEventListener('keydown', (event) => {
				if (event.isComposing || event.altKey || event.metaKey || event.ctrlKey) return;
				const atStart = input.selectionStart === 0 && input.selectionEnd === 0;
				const atEnd =
					input.selectionStart === input.value.length && input.selectionEnd === input.value.length;
				if ((event.key === 'ArrowLeft' && atStart) || (event.key === 'Backspace' && atStart)) {
					event.preventDefault();
					moveCaretOutside(-1);
				} else if (
					(event.key === 'ArrowRight' && atEnd) ||
					(event.key === 'Delete' && atEnd) ||
					event.key === 'Enter'
				) {
					event.preventDefault();
					moveCaretOutside(1);
				} else if (event.key === 'Escape') {
					event.preventDefault();
					moveCaretOutside(1);
				}
			});
			input.addEventListener('blur', () => {
				if (removeEmptyNode()) return;
				editing = false;
				render();
			});

			dom.replaceChildren(start, input, end);
			resize();
			queueMicrotask(() => {
				if (!editing || !input.isConnected) return;
				input.focus();
				input.setSelectionRange(input.value.length, input.value.length);
			});
		};

		render();
		return {
			dom,
			update(nextNode) {
				if (nextNode.type.name !== currentNode.type.name) return false;
				currentNode = nextNode;
				if (!editing) render();
				return true;
			},
			selectNode: showSource,
			deselectNode() {
				if (editing && dom.contains(dom.ownerDocument.activeElement)) return;
				const position = getPos();
				const selection = view.state.selection;
				if (selection instanceof NodeSelection && selection.from === position) return;
				editing = false;
				render();
			},
			stopEvent: (event) =>
				editing && event.target instanceof globalThis.Node && dom.contains(event.target),
			ignoreMutation: () => true
		};
	};
}

const attributes = (display: MathDisplay) => ({
	latex: {
		default: '',
		parseHTML: (element: HTMLElement) =>
			normalizeMathLatex(element.getAttribute('data-latex') ?? '', display),
		renderHTML: ({ latex }: { latex: string }) => ({ 'data-latex': latex })
	}
});

export const InlineMath = Node.create<MathOptions>({
	name: 'inlineMath',
	group: 'inline',
	inline: true,
	atom: true,
	selectable: true,
	addOptions: () => ({ sourceLabel: 'LaTeX source' }),
	addAttributes: () => attributes('inline'),
	parseHTML: () => [{ tag: '[data-hanami-math="inline"]' }],
	renderHTML: ({ HTMLAttributes }) => [
		'span',
		mergeAttributes(HTMLAttributes, {
			'data-hanami-math': 'inline',
			class: 'hanami-math hanami-math-inline',
			role: 'math'
		})
	],
	addNodeView() {
		return mathNodeView('inline', this.options.sourceLabel);
	},
	addInputRules() {
		return [mathInputRule(this.type, 'inline')];
	},
	addPasteRules() {
		return [mathPasteRule(this.type, 'inline')];
	}
});

export const BlockMath = Node.create<MathOptions>({
	name: 'blockMath',
	group: 'block',
	atom: true,
	selectable: true,
	addOptions: () => ({ sourceLabel: 'LaTeX source' }),
	addAttributes: () => attributes('block'),
	parseHTML: () => [{ tag: '[data-hanami-math="block"]' }],
	renderHTML: ({ HTMLAttributes }) => [
		'div',
		mergeAttributes(HTMLAttributes, {
			'data-hanami-math': 'block',
			class: 'hanami-math hanami-math-block',
			role: 'math'
		})
	],
	addNodeView() {
		return mathNodeView('block', this.options.sourceLabel);
	},
	addInputRules() {
		return [mathInputRule(this.type, 'block')];
	},
	addPasteRules() {
		return [mathPasteRule(this.type, 'block')];
	}
});
