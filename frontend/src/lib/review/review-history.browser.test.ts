import { afterEach, describe, expect, it, vi } from 'vitest';
import { flushSync } from 'svelte';
import type { CommentBlock, FileBlock } from '$lib/documents/schema';
import { tone } from '$lib/annotations/annotations';
import { attachRoot } from './attach-root.svelte';
import { ReviewState, type ReviewStateOptions, type SaveDocumentFn } from './review-state.svelte';
import type { LoadFilesFn } from './review-files';
import { ann, helloBase, helloBest, doc, loadedFilesFor, week } from './test-fixtures';

// Integration tests for the global undo/redo capture pipeline. They live in
// the browser project because capture is driven by attach()'s $effect, which
// the unit project's node (SSR) build compiles away.

let cleanupRoot: (() => void) | null = null;

afterEach(() => {
	cleanupRoot?.();
	cleanupRoot = null;
});

const setup = (opts: Partial<ReviewStateOptions> = {}) => {
	const loadFiles = vi.fn<LoadFilesFn>(async (input) => loadedFilesFor(input));
	const saveDocument = vi.fn<SaveDocumentFn>(async () => ({
		success: true,
		documentId: 'n3wD0cId'
	}));
	const state = new ReviewState({
		courseId: 7,
		studentId: '123',
		lang: 'en',
		document: doc(),
		documentId: 'd0000001',
		openSource: 'blocks',
		loadFiles,
		saveDocument,
		...opts
	});
	state.setTree([week()], true);
	cleanupRoot = attachRoot(state);
	flushSync();
	return { state, loadFiles, saveDocument };
};

const settle = async () => {
	flushSync();
	await Promise.resolve();
};

describe('global undo/redo capture (attach effect)', () => {
	it('captures and saves annotation color changes', async () => {
		const annotation = ann('<p>x</p>', { id: 'ToneChange01' });
		const { state, saveDocument } = setup({
			document: doc({ fileAnnotations: { [helloBest]: [annotation] } })
		});

		state.setAnnotationTone(helloBest, 'ToneChange01', 'good');
		await settle();

		expect(state.saveStatus.value).toBe('unsaved');
		expect(state.history.canUndo).toBe(true);
		await vi.waitFor(
			() =>
				expect(saveDocument).toHaveBeenCalledWith(
					expect.objectContaining({
						document: expect.objectContaining({
							fileAnnotations: expect.objectContaining({
								[helloBest]: [
									expect.objectContaining({
										tone: 'good'
									})
								]
							})
						})
					})
				),
			{ timeout: 4000 }
		);

		state.undo();
		expect(tone(state.doc.fileAnnotations[helloBest][0])).toBe('note');
	});

	it('captures one entry per mutation; undo restores and autosaves', async () => {
		const { state, saveDocument } = setup();

		const block = state.addCommentBlock(0, { content: '<p>hi</p>' });
		await settle();
		expect(state.history.canUndo).toBe(true);

		state.undo();
		expect(state.doc.blocks).toEqual([]);
		expect(state.saveStatus.value).toBe('unsaved');
		await settle();
		expect(state.history.canUndo).toBe(false);
		expect(state.history.canRedo).toBe(true);

		await vi.waitFor(
			() =>
				expect(saveDocument).toHaveBeenLastCalledWith(
					expect.objectContaining({ document: expect.objectContaining({ blocks: [] }) })
				),
			{ timeout: 4000 }
		);

		state.redo();
		expect(state.doc.blocks.map((candidate) => candidate.id)).toEqual([block.id]);
		await settle();
		expect(state.history.canUndo).toBe(true);
		expect(state.history.canRedo).toBe(false);
	});

	it('undo and redo on empty stacks return null', () => {
		const { state } = setup();
		expect(state.undo()).toBeNull();
		expect(state.redo()).toBeNull();
	});

	it('captures the coverage cascade as one atomic entry and resyncs on undo', async () => {
		const { state } = setup();

		state.setAnnotationsFor(helloBest, [ann('<p>x</p>')]);
		await settle();
		expect(state.doc.blocks.filter((block) => block.type === 'file')).toHaveLength(1);

		state.undo();
		await settle();
		expect(state.doc.blocks).toEqual([]);
		expect(state.doc.fileAnnotations[helloBest] ?? []).toEqual([]);
		expect(state.history.canUndo).toBe(false);

		// Restoring must also restore the transition count behind auto-created blocks.
		state.setAnnotationsFor(helloBest, [ann('<p>y</p>')]);
		await settle();
		expect(state.doc.blocks.filter((block) => block.type === 'file')).toHaveLength(1);
	});

	it('coalesces a typing burst into one entry', async () => {
		const { state } = setup();

		const block = state.addCommentBlock(0);
		await settle();
		state.updateCommentBlock(block.id, '<p>a</p>');
		await settle();
		state.updateCommentBlock(block.id, '<p>ab</p>');
		await settle();

		state.undo();
		expect((state.doc.blocks[0] as CommentBlock).content).toBe('');
		state.undo();
		expect(state.doc.blocks).toEqual([]);
		await settle();
		expect(state.history.canUndo).toBe(false);
	});

	it('captures openAll as a single entry', async () => {
		const { state } = setup();

		await state.openAll('1');
		await settle();
		expect(state.doc.blocks.filter((block) => block.type === 'file')).toHaveLength(3);

		state.undo();
		expect(state.doc.blocks).toEqual([]);
		await settle();
		expect(state.history.canUndo).toBe(false);
	});

	it('prefetches restored file blocks so they reload after undo', async () => {
		const { state, loadFiles } = setup();

		await state.openFile(helloBase);
		await settle();
		const block = state.doc.blocks[0] as FileBlock;
		state.removeFileBlock(block.id);
		await settle();

		state.cache.clear();
		loadFiles.mockClear();
		state.undo();
		expect(state.doc.blocks).toHaveLength(1);
		expect(loadFiles).toHaveBeenCalledTimes(1);
	});

	it('round-trips moveBlock', async () => {
		const { state } = setup();
		const first = state.addCommentBlock(0, { content: '<p>1</p>' });
		await settle();
		const second = state.addCommentBlock(1, { content: '<p>2</p>' });
		await settle();

		state.moveBlock(second.id, 0);
		await settle();
		expect(state.doc.blocks.map((block) => block.id)).toEqual([second.id, first.id]);

		state.undo();
		expect(state.doc.blocks.map((block) => block.id)).toEqual([first.id, second.id]);
	});

	it('restores retract-on-empty for auto-created blocks brought back by undo', async () => {
		const { state } = setup();

		state.setAnnotationsFor(helloBest, [ann('<p>x</p>')]);
		await settle();
		state.setAnnotationsFor(helloBest, []);
		await settle();
		expect(state.doc.blocks).toEqual([]);

		// The restored auto-block mapping must support a second retraction.
		state.undo();
		await settle();
		expect(state.doc.blocks.filter((block) => block.type === 'file')).toHaveLength(1);
		state.setAnnotationsFor(helloBest, []);
		await settle();
		expect(state.doc.blocks).toEqual([]);
	});

	it('keeps the redo stack when restore fallout captures within the grace window', async () => {
		const { state } = setup();

		const block = state.addCommentBlock(0);
		await settle();
		state.updateCommentBlock(block.id, '<p>hello</p>');
		await settle();

		state.undo();
		await settle();
		state.removeCommentBlock(block.id);
		await settle();
		expect(state.history.canRedo).toBe(true);
		state.redo();
		expect((state.doc.blocks[0] as CommentBlock).content).toBe('<p>hello</p>');
	});

	it('clears the redo stack when a real edit follows an undo', async () => {
		const { state } = setup();

		const block = state.addCommentBlock(0);
		await settle();
		state.updateCommentBlock(block.id, '<p>hello</p>');
		await settle();

		state.undo();
		await settle();
		state.updateCommentBlock(block.id, '<p>world</p>');
		await settle();
		expect(state.history.canRedo).toBe(false);
		expect(state.redo()).toBeNull();
		expect((state.doc.blocks[0] as CommentBlock).content).toBe('<p>world</p>');
	});

	it('keeps the redo stack when coverage adds a file block over an already-commented key', async () => {
		const { state } = setup({
			document: doc({ fileAnnotations: { [helloBest]: [ann('<p>x</p>')] } })
		});

		const block = state.addCommentBlock(0);
		await settle();
		state.undo();
		await settle();
		expect(state.history.canRedo).toBe(true);

		state.addFileBlock({
			weekId: 1,
			module: 'exercise1',
			filename: 'hello.py',
			exerciseId: 101,
			submissionId: 5002
		});
		await settle();
		expect(state.history.canRedo).toBe(true);
		state.redo();
		expect(state.doc.blocks.map((candidate) => candidate.id)).toEqual([block.id]);
	});

	it('keeps the redo stack when a placeholder comment is GC-ed after an undo', async () => {
		const { state } = setup({
			document: doc({ blocks: [{ type: 'comment', id: 'c1', content: '<p></p>' }] })
		});

		const added = state.addCommentBlock(1, { content: '<p>note</p>' });
		await settle();
		state.undo();
		await settle();
		expect(state.history.canRedo).toBe(true);

		state.removeCommentBlock('c1');
		await settle();
		expect(state.history.canRedo).toBe(true);
		state.redo();
		expect(state.doc.blocks.map((candidate) => candidate.id)).toEqual(['c1', added.id]);
	});

	it('keeps the redo stack when a placeholder annotation is dropped after an undo', async () => {
		const { state } = setup({
			document: doc({
				blocks: [
					{
						type: 'file',
						id: 'f1',
						ref: {
							weekId: 1,
							module: 'exercise1',
							filename: 'hello.py',
							exerciseId: 101,
							submissionId: 5002
						}
					}
				],
				fileAnnotations: { [helloBest]: [ann('<p></p>')] }
			})
		});

		const block = state.addCommentBlock(0, { content: '<p>note</p>' });
		await settle();
		state.undo();
		await settle();
		expect(state.history.canRedo).toBe(true);

		state.deleteAnnotationsFor(helloBest);
		await settle();
		expect(state.history.canRedo).toBe(true);
		state.redo();
		expect(state.doc.blocks.map((candidate) => candidate.id)).toEqual([block.id, 'f1']);
	});

	it('round-trips removeCommentBlock and deleteAnnotationsFor', async () => {
		const { state } = setup({
			document: doc({
				blocks: [{ type: 'comment', id: 'c1', content: '<p>hi</p>' }],
				fileAnnotations: { [helloBest]: [ann('<p>x</p>')] }
			})
		});

		state.removeCommentBlock('c1');
		await settle();
		state.deleteAnnotationsFor(helloBest);
		await settle();
		expect(state.doc.blocks).toEqual([]);
		expect(state.doc.fileAnnotations[helloBest]).toBeUndefined();

		state.undo();
		expect(state.doc.fileAnnotations[helloBest]).toHaveLength(1);
		state.undo();
		expect(state.doc.blocks.map((block) => block.id)).toEqual(['c1']);
	});
});
