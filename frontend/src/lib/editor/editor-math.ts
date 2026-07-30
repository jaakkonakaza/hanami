import type { Editor } from '@tiptap/core';
import { NodeSelection } from '@tiptap/pm/state';

export function insertInlineMath(editor: Editor): void {
	if (editor.isActive('codeBlock')) return;
	const node = editor.schema.nodes.inlineMath.create({ latex: '' });
	const transaction = editor.state.tr.replaceSelectionWith(node);
	const position = transaction.selection.from - node.nodeSize;
	if (transaction.doc.nodeAt(position)?.type !== node.type) return;
	editor.view.dispatch(transaction);
	editor.view.dispatch(
		editor.view.state.tr.setSelection(NodeSelection.create(editor.view.state.doc, position))
	);
}
