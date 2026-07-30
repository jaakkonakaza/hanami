import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { FileBlock } from '$lib/documents/schema';
import { fileKey, parseFileKey } from '$lib/submissions/model/file-ref';
import {
	ann,
	deferred,
	doc,
	extraBase,
	extraBest,
	helloBase,
	helloBest,
	helloOld,
	loadedFilesFor,
	utilBase,
	utilBest,
	week
} from './test-fixtures';
import { ReviewState, type ReviewStateOptions, type SaveDocumentFn } from './review-state.svelte';
import type { LoadFilesFn } from './review-files';
import { reviewUrl } from './url';

let loadFiles: ReturnType<typeof vi.fn<LoadFilesFn>>;
let saveDocument: ReturnType<typeof vi.fn<SaveDocumentFn>>;

beforeEach(() => {
	vi.useFakeTimers();
	loadFiles = vi.fn<LoadFilesFn>(async (input) => loadedFilesFor(input));
	saveDocument = vi.fn<SaveDocumentFn>(async () => ({ success: true, documentId: 'n3wD0cId' }));
});

afterEach(() => {
	vi.clearAllTimers();
	vi.useRealTimers();
});

const newState = (options: Partial<ReviewStateOptions> = {}): ReviewState => {
	const state = new ReviewState({
		courseId: 7,
		studentId: '123',
		lang: 'en',
		document: doc(),
		documentId: 'd0000001',
		loadFiles,
		saveDocument,
		...options
	});
	state.setTree([week()], true);
	return state;
};

export type { FileBlock };
export {
	ReviewState,
	ann,
	deferred,
	describe,
	doc,
	expect,
	extraBase,
	extraBest,
	fileKey,
	helloBase,
	helloBest,
	helloOld,
	it,
	loadFiles,
	loadedFilesFor,
	newState,
	parseFileKey,
	reviewUrl,
	saveDocument,
	utilBase,
	utilBest,
	vi,
	week
};
