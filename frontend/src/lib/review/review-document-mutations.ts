import type { CommentBlock, Document, FileBlock } from '$lib/documents/schema';
import { generatedId } from '$lib/utils/generated-id';
import { fileKey, type FileRef } from '$lib/submissions/model/file-ref';

export class ReviewDocumentMutations {
	constructor(
		private readonly document: () => Document,
		private readonly changed: () => void
	) {}

	addFile(ref: FileRef, index?: number): FileBlock | null {
		const blocks = this.document().blocks;
		const key = fileKey(ref);
		if (blocks.some((block) => block.type === 'file' && fileKey(block.ref) === key)) return null;
		const block: FileBlock = { type: 'file', id: generatedId(), ref: { ...ref } };
		blocks.splice(this.insertIndex(index), 0, block);
		this.changed();
		return block;
	}

	removeFile(blockId: string): FileBlock | null {
		const blocks = this.document().blocks;
		const index = blocks.findIndex((block) => block.type === 'file' && block.id === blockId);
		if (index === -1) return null;
		const [block] = blocks.splice(index, 1);
		this.changed();
		return block as FileBlock;
	}

	addComment(
		index?: number,
		initial?: Partial<Pick<CommentBlock, 'content' | 'staffOnly'>>
	): CommentBlock {
		const block: CommentBlock = {
			type: 'comment',
			id: generatedId(),
			content: initial?.content ?? '',
			...(initial?.staffOnly !== undefined ? { staffOnly: initial.staffOnly } : {})
		};
		this.document().blocks.splice(this.insertIndex(index), 0, block);
		this.changed();
		return block;
	}

	updateComment(id: string, content: string): void {
		const block = this.comment(id);
		if (!block || block.content === content) return;
		block.content = content;
		this.changed();
	}

	setCommentStaffOnly(id: string, staffOnly: boolean): void {
		const block = this.comment(id);
		if (!block || (block.staffOnly ?? false) === staffOnly) return;
		block.staffOnly = staffOnly;
		this.changed();
	}

	removeComment(id: string): void {
		const blocks = this.document().blocks;
		const index = blocks.findIndex((block) => block.type === 'comment' && block.id === id);
		if (index === -1) return;
		blocks.splice(index, 1);
		this.changed();
	}

	move(blockId: string, toIndex: number): void {
		const blocks = this.document().blocks;
		const from = blocks.findIndex((block) => block.id === blockId);
		if (from === -1) return;
		const to = Math.max(0, Math.min(blocks.length - 1, toIndex));
		if (from === to) return;
		const [block] = blocks.splice(from, 1);
		blocks.splice(to, 0, block);
		this.changed();
	}

	private comment(id: string): CommentBlock | null {
		return (
			this.document().blocks.find(
				(block): block is CommentBlock => block.type === 'comment' && block.id === id
			) ?? null
		);
	}

	private insertIndex(index?: number): number {
		return index === undefined
			? this.document().blocks.length
			: Math.max(0, Math.min(this.document().blocks.length, index));
	}
}
