import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { newAnnotation } from '$lib/annotations/annotations';
import type { Annotation, Block, CommentBlock, FileBlock } from '$lib/documents/schema';
import type { SourceRegion } from '$lib/annotations/annotations';
import {
	diffSingleContentTarget,
	ReviewHistory,
	type FocusedHistoryEditor,
	type HistoryDoc
} from './history.svelte';

const helloBest = '1/exercise1/hello.py@101:5002';

const fileBlock = (id = 'file-1'): FileBlock => ({
	type: 'file',
	id,
	ref: {
		weekId: 1,
		module: 'exercise1',
		filename: 'hello.py',
		exerciseId: 101,
		submissionId: 5002
	}
});

const commentBlock = (id: string, content: string, staffOnly?: boolean): CommentBlock => ({
	type: 'comment',
	id,
	content,
	...(staffOnly !== undefined ? { staffOnly } : {})
});

const ann = (id: string, content: string, region: Partial<SourceRegion> = {}): Annotation =>
	newAnnotation(
		{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 5, ...region },
		{ id, contentHtml: content }
	);

const doc = (
	blocks: Block[] = [],
	fileAnnotations: Record<string, Annotation[]> = {}
): HistoryDoc => ({ blocks, fileAnnotations });

const focusedEditor = (composing = false): FocusedHistoryEditor => ({
	targetId: 'c1',
	composing,
	selection: { type: 'text', anchor: 1, head: 1 }
});

beforeEach(() => {
	vi.useFakeTimers();
});

afterEach(() => {
	vi.clearAllTimers();
	vi.useRealTimers();
});

/** Flushes the queued capture microtask. */
const flushCapture = () => Promise.resolve();

describe('diffSingleContentTarget', () => {
	it('finds a single comment block content change', () => {
		const before = doc([commentBlock('c1', '<p>a</p>')]);
		const after = doc([commentBlock('c1', '<p>ab</p>')]);
		expect(diffSingleContentTarget(before, after)).toEqual({ kind: 'comment', id: 'c1' });
	});

	it('finds a single annotation content change', () => {
		const before = doc([fileBlock()], { [helloBest]: [ann('Annotation01', '<p>x</p>')] });
		const after = doc([fileBlock()], { [helloBest]: [ann('Annotation01', '<p>xy</p>')] });
		expect(diffSingleContentTarget(before, after)).toEqual({
			kind: 'annotation',
			id: 'Annotation01'
		});
	});

	it('returns null when a block is added', () => {
		const before = doc([commentBlock('c1', '')]);
		const after = doc([commentBlock('c1', ''), commentBlock('c2', '')]);
		expect(diffSingleContentTarget(before, after)).toBeNull();
	});

	it('returns null when blocks are reordered', () => {
		const before = doc([commentBlock('c1', 'a'), commentBlock('c2', 'b')]);
		const after = doc([commentBlock('c2', 'b'), commentBlock('c1', 'a')]);
		expect(diffSingleContentTarget(before, after)).toBeNull();
	});

	it('returns null when an annotation range changes', () => {
		const before = doc([fileBlock()], { [helloBest]: [ann('Annotation01', 'x')] });
		const after = doc([fileBlock()], {
			[helloBest]: [ann('Annotation01', 'x', { endLine: 3 })]
		});
		expect(diffSingleContentTarget(before, after)).toBeNull();
	});

	it('returns null when staffOnly toggles', () => {
		const before = doc([commentBlock('c1', 'a')]);
		const after = doc([commentBlock('c1', 'a', true)]);
		expect(diffSingleContentTarget(before, after)).toBeNull();
	});

	it('returns null when two targets change content', () => {
		const before = doc([commentBlock('c1', 'a')], {
			[helloBest]: [ann('Annotation01', 'x')]
		});
		const after = doc([commentBlock('c1', 'b')], {
			[helloBest]: [ann('Annotation01', 'y')]
		});
		expect(diffSingleContentTarget(before, after)).toBeNull();
	});

	it('returns null for identical docs', () => {
		const before = doc([commentBlock('c1', 'a')]);
		const after = doc([commentBlock('c1', 'a')]);
		expect(diffSingleContentTarget(before, after)).toBeNull();
	});

	it('ignores empty annotation arrays on either side', () => {
		const before = doc([commentBlock('c1', 'a')], { [helloBest]: [] });
		const after = doc([commentBlock('c1', 'b')]);
		expect(diffSingleContentTarget(before, after)).toEqual({ kind: 'comment', id: 'c1' });
	});
});

describe('ReviewHistory', () => {
	const setup = (
		initial: HistoryDoc = doc(),
		readFocusedEditor?: () => FocusedHistoryEditor | null
	) => {
		let current = initial;
		const history = new ReviewHistory(readFocusedEditor);
		history.init(() => current);
		return {
			history,
			commit: async (next: HistoryDoc) => {
				current = next;
				history.scheduleCapture();
				await flushCapture();
			},
			get current() {
				return current;
			},
			set current(value: HistoryDoc) {
				current = value;
			}
		};
	};

	it('captures one entry per change and round-trips undo/redo', async () => {
		const s = setup();
		await s.commit(doc([commentBlock('c1', '')]));
		expect(s.history.canUndo).toBe(true);
		expect(s.history.canRedo).toBe(false);

		const undone = s.history.undo();
		expect(undone?.doc).toEqual(doc());
		expect(s.history.canUndo).toBe(false);
		expect(s.history.canRedo).toBe(true);

		const redone = s.history.redo();
		expect(redone?.doc).toEqual(doc([commentBlock('c1', '')]));
		expect(s.history.canUndo).toBe(true);
		expect(s.history.canRedo).toBe(false);
	});

	it('returns null on empty stacks', () => {
		const s = setup();
		expect(s.history.undo()).toBeNull();
		expect(s.history.redo()).toBeNull();
	});

	it('records nothing when the state is unchanged', async () => {
		const s = setup(doc([commentBlock('c1', 'a')]));
		await s.commit(doc([commentBlock('c1', 'a')]));
		expect(s.history.canUndo).toBe(false);
	});

	it('folds multiple schedules in one flush into one capture', async () => {
		const s = setup();
		s.current = doc([commentBlock('c1', '')]);
		s.history.scheduleCapture();
		s.current = doc([commentBlock('c1', ''), fileBlock()]);
		s.history.scheduleCapture();
		await flushCapture();
		expect(s.history.canUndo).toBe(true);
		const undone = s.history.undo();
		expect(undone?.doc).toEqual(doc());
		expect(s.history.canUndo).toBe(false);
	});

	it('cancels composition retries when disposed', async () => {
		let composing = true;
		const s = setup(doc(), () => focusedEditor(composing));
		s.current = doc([commentBlock('c1', '')]);
		s.history.scheduleCapture();
		await flushCapture();
		expect(vi.getTimerCount()).toBe(1);

		s.history.dispose();
		composing = false;
		expect(vi.getTimerCount()).toBe(0);
		vi.runAllTimers();
		expect(s.history.canUndo).toBe(false);
	});

	it('coalesces consecutive content changes to the same target', async () => {
		const s = setup(doc([commentBlock('c1', '')]));
		await s.commit(doc([commentBlock('c1', '<p>a</p>')]));
		await s.commit(doc([commentBlock('c1', '<p>ab</p>')]));
		await s.commit(doc([commentBlock('c1', '<p>abc</p>')]));

		const undone = s.history.undo();
		expect(undone?.doc).toEqual(doc([commentBlock('c1', '')]));
		expect(s.history.canUndo).toBe(false);
	});

	it('splits the run when the coalescing window expires', async () => {
		const s = setup(doc([commentBlock('c1', '')]));
		await s.commit(doc([commentBlock('c1', '<p>a</p>')]));
		vi.advanceTimersByTime(2000);
		await s.commit(doc([commentBlock('c1', '<p>ab</p>')]));

		expect(s.history.undo()?.doc).toEqual(doc([commentBlock('c1', '<p>a</p>')]));
		expect(s.history.undo()?.doc).toEqual(doc([commentBlock('c1', '')]));
	});

	it('splits the run on a different target', async () => {
		const s = setup(doc([commentBlock('c1', ''), commentBlock('c2', '')]));
		await s.commit(doc([commentBlock('c1', 'a'), commentBlock('c2', '')]));
		await s.commit(doc([commentBlock('c1', 'a'), commentBlock('c2', 'b')]));

		expect(s.history.undo()?.doc).toEqual(doc([commentBlock('c1', 'a'), commentBlock('c2', '')]));
		expect(s.history.undo()?.doc).toEqual(doc([commentBlock('c1', ''), commentBlock('c2', '')]));
	});

	it('splits the run on breakCoalescing (editor blur)', async () => {
		const s = setup(doc([commentBlock('c1', '')]));
		await s.commit(doc([commentBlock('c1', 'a')]));
		s.history.breakCoalescing();
		await s.commit(doc([commentBlock('c1', 'ab')]));

		expect(s.history.undo()?.doc).toEqual(doc([commentBlock('c1', 'a')]));
		expect(s.history.undo()?.doc).toEqual(doc([commentBlock('c1', '')]));
	});

	it('never coalesces across an undo', async () => {
		const s = setup(doc([commentBlock('c1', '')]));
		await s.commit(doc([commentBlock('c1', 'a')]));
		const undone = s.history.undo()!;
		s.current = undone.doc;
		s.history.markRestored(undone.doc, JSON.stringify(undone.doc), undone.focus);
		await s.commit(doc([commentBlock('c1', 'b')]));

		expect(s.history.undo()?.doc).toEqual(doc([commentBlock('c1', '')]));
	});

	it('never coalesces structural changes', async () => {
		const s = setup(doc([commentBlock('c1', '')]));
		await s.commit(doc([commentBlock('c1', 'a')]));
		await s.commit(doc([commentBlock('c1', 'a'), fileBlock()]));
		await s.commit(doc([commentBlock('c1', 'a')]));

		s.history.undo();
		s.history.undo();
		expect(s.history.undo()?.doc).toEqual(doc([commentBlock('c1', '')]));
	});

	it('clears the redo stack on a new capture past the post-undo grace window', async () => {
		const s = setup();
		await s.commit(doc([commentBlock('c1', '')]));
		s.history.undo();
		expect(s.history.canRedo).toBe(true);
		vi.advanceTimersByTime(500);
		s.current = doc([fileBlock()]);
		s.history.scheduleCapture();
		await flushCapture();
		expect(s.history.canRedo).toBe(false);
	});

	it('preserves the redo stack for captures inside the post-undo grace window', async () => {
		const s = setup();
		await s.commit(doc([commentBlock('c1', '')]));
		vi.advanceTimersByTime(2000);
		await s.commit(doc([commentBlock('c1', 'hello')]));
		const undone = s.history.undo()!;
		s.current = undone.doc;
		s.history.markRestored(undone.doc, JSON.stringify(undone.doc), undone.focus);
		vi.advanceTimersByTime(150);
		await s.commit(doc([]));
		expect(s.history.canRedo).toBe(true);
		expect(s.history.redo()?.doc).toEqual(doc([commentBlock('c1', 'hello')]));
	});

	it('clears the recorded focus on breakCoalescing (blur)', async () => {
		let editor: FocusedHistoryEditor | null = focusedEditor();
		const s = setup(doc([commentBlock('c1', '')]), () => editor);
		await s.commit(doc([commentBlock('c1', 'a')]));
		// A structural change after blur must not restore stale editor focus.
		editor = null;
		s.history.breakCoalescing();
		vi.advanceTimersByTime(2000);
		await s.commit(doc([commentBlock('c1', 'a'), fileBlock()]));
		expect(s.history.undo()?.focus).toBeNull();
	});

	it('records no entry after a restore is marked (undo echo)', async () => {
		const s = setup();
		await s.commit(doc([commentBlock('c1', '')]));
		const undone = s.history.undo()!;
		s.current = undone.doc;
		s.history.markRestored(undone.doc, JSON.stringify(undone.doc), undone.focus);
		s.history.scheduleCapture();
		await flushCapture();
		expect(s.history.canUndo).toBe(false);
		expect(s.history.canRedo).toBe(true);
	});

	it('shares snapshots by reference between adjacent entries', async () => {
		const s = setup();
		await s.commit(doc([commentBlock('c1', '')]));
		vi.advanceTimersByTime(2000);
		await s.commit(doc([commentBlock('c1', 'a')]));

		const bBefore = s.history.undo()!.doc;
		s.history.undo();
		const aAfter = s.history.redo()!.doc;
		expect(bBefore).toBe(aAfter);
	});

	it('caps the undo stack and drops the oldest entries', async () => {
		const s = setup();
		for (let i = 1; i <= 120; i++) {
			vi.advanceTimersByTime(2000);
			await s.commit(doc([commentBlock('c1', `rev-${i}`)]));
		}
		let undos = 0;
		while (s.history.undo() !== null) undos++;
		expect(undos).toBe(100);
	});

	it('captures the focused editor selection and coalesces only within it', async () => {
		const s = setup(doc([commentBlock('c1', ''), commentBlock('c2', '')]), () => focusedEditor());
		await s.commit(doc([commentBlock('c1', 'a'), commentBlock('c2', '')]));

		const entryFocus = s.history.undo()!;
		expect(entryFocus.focus).toEqual(null);
		const redone = s.history.redo()!;
		expect(redone.focus).toEqual({
			targetId: 'c1',
			selection: { type: 'text', anchor: 1, head: 1 }
		});

		// Programmatic edits to c2 must not coalesce while focus remains in c1.
		s.current = redone.doc;
		s.history.markRestored(redone.doc, JSON.stringify(redone.doc), redone.focus);
		await s.commit(doc([commentBlock('c1', 'a'), commentBlock('c2', 'x')]));
		await s.commit(doc([commentBlock('c1', 'a'), commentBlock('c2', 'xy')]));
		expect(s.history.undo()?.doc).toEqual(doc([commentBlock('c1', 'a'), commentBlock('c2', 'x')]));
	});

	it('defers capture while the focused editor is composing (IME)', async () => {
		let editor = focusedEditor(true);
		const s = setup(doc([commentBlock('c1', '')]), () => editor);
		s.current = doc([commentBlock('c1', 'あ')]);
		s.history.scheduleCapture();
		await flushCapture();
		expect(s.history.canUndo).toBe(false);

		editor = focusedEditor();
		vi.advanceTimersByTime(100);
		await flushCapture();
		expect(s.history.canUndo).toBe(true);
	});
});
