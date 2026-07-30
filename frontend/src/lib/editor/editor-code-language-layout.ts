import type { Editor } from '@tiptap/core';

export type CodeLanguageControl = {
	position: number;
	language: string;
	top: number;
	left: number;
};

export function codeLanguageControls(
	editor: Editor,
	rootElement: HTMLElement | null
): CodeLanguageControl[] {
	if (!rootElement) return [];
	const rootRect = rootElement.getBoundingClientRect();
	const controls: CodeLanguageControl[] = [];
	editor.state.doc.descendants((node, position) => {
		if (node.type.name !== 'codeBlock') return;
		const nodeDom = editor.view.nodeDOM(position);
		const nodeElement = nodeDom instanceof HTMLElement ? nodeDom : null;
		const codeBlock = nodeElement?.matches('pre') ? nodeElement : nodeElement?.querySelector('pre');
		if (!codeBlock) return;
		const codeRect = codeBlock.getBoundingClientRect();
		controls.push({
			position,
			language: node.attrs.language ?? ' ',
			top: codeRect.top - rootRect.top + 4,
			left: codeRect.left - rootRect.left + 6
		});
	});
	return controls;
}
