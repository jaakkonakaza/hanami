import type { Editor } from '@tiptap/core';

export function trimTrailingEmptyBlocks(editor: Editor): void {
	const { doc } = editor.state;
	let cut = doc.content.size;
	let trimmed = false;
	for (let index = doc.childCount - 1; index > 0; index -= 1) {
		const node = doc.child(index);
		if (node.type.name !== 'paragraph' || node.content.size !== 0) break;
		cut -= node.nodeSize;
		trimmed = true;
	}
	if (trimmed) editor.commands.deleteRange({ from: cut, to: doc.content.size });
}
