import type { Editor } from '@tiptap/core';

export type EditorAlignment = 'heading1' | 'heading2' | 'paragraph' | 'code-block';

export const editorToolbarButtonClass =
	'inline-flex size-[24px] flex-none! items-center justify-center rounded-md border-0! p-0 transition-colors duration-150 hover:preset-tonal hover:filter-none! focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-focus-ring data-[focus-visible]:outline-2 data-[focus-visible]:outline-offset-1 data-[focus-visible]:outline-focus-ring';

export function editorAlignment(editor: Editor): EditorAlignment {
	if (editor.isActive('heading', { level: 1 })) return 'heading1';
	if (editor.isActive('heading', { level: 2 })) return 'heading2';
	if (editor.isActive('codeBlock')) return 'code-block';
	return 'paragraph';
}

export function editorFormats(editor: Editor): string[] {
	return [
		editor.isActive('bold') ? 'bold' : '',
		editor.isActive('italic') ? 'italic' : '',
		editor.isActive('code') ? 'code' : ''
	].filter(Boolean);
}

export function applyEditorAlignment(editor: Editor, alignment: EditorAlignment): void {
	const command = editor.chain().focus();
	if (alignment === 'heading1') command.toggleHeading({ level: 1 });
	else if (alignment === 'heading2') command.toggleHeading({ level: 2 });
	else if (alignment === 'code-block') command.setCodeBlock();
	else command.setParagraph();
	command.run();
}

export function applyEditorFormats(editor: Editor, formats: string[]): void {
	const command = editor.chain().focus();
	if (formats.includes('bold')) command.setBold();
	else command.unsetBold();
	if (formats.includes('italic')) command.setItalic();
	else command.unsetItalic();
	if (formats.includes('code')) command.setCode();
	else command.unsetCode();
	command.run();
}

export function setEditorCodeLanguage(editor: Editor, position: number, language: string): void {
	const node = editor.state.doc.nodeAt(position);
	if (node?.type.name !== 'codeBlock') return;
	editor.view.dispatch(
		editor.state.tr.setNodeMarkup(position, undefined, { ...node.attrs, language })
	);
}
