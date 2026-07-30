import type { Editor } from '@tiptap/core';
import { isEmptyHtml, type Annotation, type Block } from '$lib/documents/schema';
import { annotationId, contentMarkdown, isStaffOnly, regionOf } from '$lib/annotations/annotations';
import { fileKey } from '$lib/submissions/model/file-ref';
import { mapNonEmptyAnnotations } from './fingerprint';

/**
 * The undoable document state. Title and sharing use native input undo instead.
 * Snapshots are plain objects, never Svelte proxies.
 */
export type HistoryDoc = {
	blocks: Block[];
	fileAnnotations: Record<string, Annotation[]>;
	/** Auto-created file blocks that must retract when their annotations become empty. */
	autoBlockIds?: [string, string][];
};

/** The sole editor changed by an entry, or null for a structural change. */
export type HistoryTarget = { kind: 'annotation' | 'comment'; id: string } | null;

/** Focused editor at commit time; selection is ProseMirror Selection.toJSON(). */
export type FocusInfo = { targetId: string; selection: unknown } | null;

export type HistoryEntry = {
	/** Shared with the preceding entry's `after`; clone before mutation. */
	before: HistoryDoc;
	after: HistoryDoc;
	/** Canonical JSON used for equality checks. */
	afterKey: string;
	target: HistoryTarget;
	focusBefore: FocusInfo;
	focusAfter: FocusInfo;
	committedAt: number;
};

export type RestoreResult = {
	doc: HistoryDoc;
	focus: FocusInfo;
	target: HistoryTarget;
};

export type FocusedHistoryEditor = {
	targetId: string;
	composing: boolean;
	selection: unknown;
};

export const REVIEW_HISTORY_CONTEXT = Symbol('review-history');

const MAX_ENTRIES = 100;
const COALESCE_MS = 1200;

/** Document structure without editor content. */
const structuralKey = (doc: HistoryDoc): string => {
	const blocks = doc.blocks.map((block) =>
		block.type === 'file'
			? ['file', block.id, fileKey(block.ref)]
			: ['comment', block.id, block.staffOnly ?? false]
	);
	const annotations = mapNonEmptyAnnotations(doc.fileAnnotations, (annotation) => [
		annotationId(annotation),
		regionOf(annotation),
		isStaffOnly(annotation)
	]);
	return JSON.stringify([blocks, annotations]);
};

/** Requires equal structure and returns the only editor whose content changed. */
const singleContentTarget = (before: HistoryDoc, after: HistoryDoc): HistoryTarget => {
	const changed: NonNullable<HistoryTarget>[] = [];
	for (let i = 0; i < after.blocks.length; i++) {
		const beforeBlock = before.blocks[i];
		const afterBlock = after.blocks[i];
		if (
			beforeBlock.type === 'comment' &&
			afterBlock.type === 'comment' &&
			beforeBlock.content !== afterBlock.content
		) {
			changed.push({ kind: 'comment', id: afterBlock.id });
			if (changed.length > 1) return null;
		}
	}
	const beforeContents = new Map<string, string>();
	for (const list of Object.values(before.fileAnnotations)) {
		for (const annotation of list) {
			beforeContents.set(annotationId(annotation), contentMarkdown(annotation));
		}
	}
	for (const list of Object.values(after.fileAnnotations)) {
		for (const annotation of list) {
			if (beforeContents.get(annotationId(annotation)) !== contentMarkdown(annotation)) {
				changed.push({ kind: 'annotation', id: annotationId(annotation) });
				if (changed.length > 1) return null;
			}
		}
	}
	return changed.length === 1 ? changed[0] : null;
};

/** Returns the only changed editor when two snapshots have identical structure. */
export function diffSingleContentTarget(before: HistoryDoc, after: HistoryDoc): HistoryTarget {
	if (structuralKey(before) !== structuralKey(after)) return null;
	return singleContentTarget(before, after);
}

/** Shape used to separate user edits from cleanup after a restore. */
type CleanupShape = {
	commentContentById: Map<string, string>;
	fileKeys: Set<string>;
	coveredKeys: Set<string>;
	annotationContentById: Map<string, string>;
};

const cleanupShape = (doc: HistoryDoc): CleanupShape => {
	const commentContentById = new Map<string, string>();
	const fileKeys = new Set<string>();
	for (const block of doc.blocks) {
		if (block.type === 'comment') commentContentById.set(block.id, block.content);
		else fileKeys.add(fileKey(block.ref));
	}
	const coveredKeys = new Set<string>();
	const annotationContentById = new Map<string, string>();
	for (const [key, list] of Object.entries(doc.fileAnnotations)) {
		for (const annotation of list) {
			const content = contentMarkdown(annotation);
			annotationContentById.set(annotationId(annotation), content);
			if (content.trim() !== '') coveredKeys.add(key);
		}
	}
	return { commentContentById, fileKeys, coveredKeys, annotationContentById };
};

/**
 * Detects cleanup caused by a restore, such as removing empty annotations or
 * repairing file-block coverage. Cleanup may preserve an extra redo branch,
 * but it never overwrites user text.
 */
function isDerivedCleanup(before: HistoryDoc, after: HistoryDoc): boolean {
	const b = cleanupShape(before);
	const a = cleanupShape(after);

	for (const [id, content] of a.commentContentById) {
		const original = b.commentContentById.get(id);
		// A restore may normalize empty content but never adds comment blocks.
		if (original === undefined) return false;
		if (content !== original && !(isEmptyHtml(content) && isEmptyHtml(original))) return false;
	}
	for (const [id, content] of b.commentContentById) {
		if (a.commentContentById.has(id)) continue;
		if (!isEmptyHtml(content)) return false;
	}

	for (const key of a.fileKeys) {
		// Coverage repair adds blocks only for files that already had annotations.
		if (!b.fileKeys.has(key) && !b.coveredKeys.has(key)) return false;
	}
	for (const key of b.fileKeys) {
		// Cleanup retracts a block only after its non-empty annotations are gone.
		if (!a.fileKeys.has(key) && a.coveredKeys.has(key)) return false;
	}

	for (const [id, content] of a.annotationContentById) {
		const original = b.annotationContentById.get(id);
		// Annotation markdown is canonical, so a blank string is the only empty value.
		if (original === undefined) {
			if (content.trim() !== '') return false;
		} else if (content !== original && !(content.trim() === '' && original.trim() === '')) {
			return false;
		}
	}
	for (const [id, content] of b.annotationContentById) {
		if (a.annotationContentById.has(id)) continue;
		if (content.trim() !== '') return false;
	}

	return true;
}

/**
 * Undo and redo history for the review surface. Captures within one effect
 * flush share an entry. Restore cleanup is recognized by structure, not timing.
 */
export class ReviewHistory {
	// History snapshots are shared by reference and must not become deep proxies.
	#undo = $state.raw<HistoryEntry[]>([]);
	#redo = $state.raw<HistoryEntry[]>([]);

	/** Mounted TipTap editors by annotation id / comment-block id. */
	readonly editors = new Map<string, () => Editor | null>();
	readonly #readFocusedEditor: (() => FocusedHistoryEditor | null) | undefined;

	/** Handles native undo events that do not reach the window keydown handler. */
	requestUndo: (() => void) | null = null;
	requestRedo: (() => void) | null = null;

	#read: (() => HistoryDoc) | null = null;
	#lastCommitted!: HistoryDoc;
	#lastCommittedKey = '';
	/** Cached so each capture serializes only the new structure. */
	#lastCommittedStructural = '';
	#lastFocus: FocusInfo = null;
	#pending = false;
	#coalesceBroken = false;
	#compositionRetry: ReturnType<typeof setTimeout> | undefined;
	#disposed = false;

	constructor(readFocusedEditor?: () => FocusedHistoryEditor | null) {
		this.#readFocusedEditor = readFocusedEditor;
	}

	get canUndo(): boolean {
		return this.#undo.length > 0;
	}

	get canRedo(): boolean {
		return this.#redo.length > 0;
	}

	init(read: () => HistoryDoc): void {
		clearTimeout(this.#compositionRetry);
		this.#compositionRetry = undefined;
		this.#disposed = false;
		this.#read = read;
		this.#lastCommitted = read();
		this.#lastCommittedKey = JSON.stringify(this.#lastCommitted);
		this.#lastCommittedStructural = structuralKey(this.#lastCommitted);
		this.#lastFocus = null;
		this.#undo = [];
		this.#redo = [];
		this.#pending = false;
		this.#coalesceBroken = false;
	}

	/** Ends a typing run and prevents the next undo from restoring stale focus. */
	breakCoalescing(): void {
		this.#coalesceBroken = true;
		this.#lastFocus = null;
	}

	scheduleCapture(): void {
		if (this.#disposed || this.#pending) return;
		this.#pending = true;
		queueMicrotask(() => this.#runCapture());
	}

	dispose(): void {
		this.#disposed = true;
		clearTimeout(this.#compositionRetry);
		this.#compositionRetry = undefined;
		this.#pending = false;
		this.#read = null;
		this.editors.clear();
		this.requestUndo = null;
		this.requestRedo = null;
	}

	undo(): RestoreResult | null {
		const entry = this.#undo.at(-1);
		if (!entry) return null;
		this.#undo = this.#undo.slice(0, -1);
		this.#redo = [...this.#redo, entry];
		this.#coalesceBroken = true;
		return { doc: entry.before, focus: entry.focusBefore, target: entry.target };
	}

	redo(): RestoreResult | null {
		const entry = this.#redo.at(-1);
		if (!entry) return null;
		this.#redo = this.#redo.slice(0, -1);
		this.#undo = [...this.#undo, entry];
		this.#coalesceBroken = true;
		return { doc: entry.after, focus: entry.focusAfter, target: entry.target };
	}

	/** Marks a restored snapshot before effects can capture it as a new edit. */
	markRestored(doc: HistoryDoc, key: string, focus: FocusInfo): void {
		this.#lastCommitted = doc;
		this.#lastCommittedKey = key;
		this.#lastCommittedStructural = structuralKey(doc);
		this.#lastFocus = focus;
	}

	#focusedEditor(): FocusedHistoryEditor | null {
		if (this.#readFocusedEditor) return this.#readFocusedEditor();
		for (const [id, get] of this.editors) {
			const editor = get();
			if (editor?.isFocused) {
				return {
					targetId: id,
					composing: editor.view.composing,
					selection: editor.state.selection.toJSON()
				};
			}
		}
		return null;
	}

	#runCapture(): void {
		if (this.#disposed) {
			this.#pending = false;
			return;
		}
		const focused = this.#focusedEditor();
		if (focused?.composing) {
			// Delay snapshots during IME composition. Leaving #pending true folds
			// later schedules into this retry.
			clearTimeout(this.#compositionRetry);
			this.#compositionRetry = setTimeout(() => {
				this.#compositionRetry = undefined;
				this.#runCapture();
			}, 100);
			return;
		}
		this.#compositionRetry = undefined;
		this.#pending = false;
		const after = this.#read?.();
		if (!after) return;
		const afterKey = JSON.stringify(after);
		if (afterKey === this.#lastCommittedKey) return;

		const afterStructural = structuralKey(after);
		const target =
			afterStructural === this.#lastCommittedStructural
				? singleContentTarget(this.#lastCommitted, after)
				: null;
		const focusAfter: FocusInfo = focused
			? { targetId: focused.targetId, selection: focused.selection }
			: null;
		const now = Date.now();
		const top = this.#undo.at(-1);
		const coalesce =
			target !== null &&
			!this.#coalesceBroken &&
			top !== undefined &&
			top.target !== null &&
			top.target.kind === target.kind &&
			top.target.id === target.id &&
			now - top.committedAt <= COALESCE_MS &&
			// Typing implies focus in the target; a blur naturally splits the
			// run. Without any focused editor (programmatic edits, unit tests)
			// coalesce on target + time alone.
			(focused === null || focusAfter?.targetId === target.id);

		if (coalesce) {
			Object.assign(top, { after, afterKey, focusAfter, committedAt: now });
		} else {
			const entry: HistoryEntry = {
				before: this.#lastCommitted,
				after,
				afterKey,
				target,
				focusBefore: this.#lastFocus,
				focusAfter,
				committedAt: now
			};
			const next = [...this.#undo, entry];
			this.#undo = next.length > MAX_ENTRIES ? next.slice(next.length - MAX_ENTRIES) : next;
			this.#coalesceBroken = false;
		}
		// Restore fallout (GC, coverage retraction) keeps the redo stack so the
		// recently undone text stays recoverable; any user-driven capture clears it.
		if (!isDerivedCleanup(this.#lastCommitted, after)) this.#redo = [];
		this.#lastCommitted = after;
		this.#lastCommittedKey = afterKey;
		this.#lastCommittedStructural = afterStructural;
		this.#lastFocus = focusAfter;
	}
}
