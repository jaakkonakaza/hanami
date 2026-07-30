import { describe, expect, it, vi } from 'vitest';
import {
	StaffDocumentPageState,
	type StaffDocumentPage,
	type StaffDocumentPageLoader
} from './staff-document-page.svelte';

const document = (id: string, studentId = 1) => ({
	id,
	studentId,
	student: null,
	title: id,
	commentCount: 0,
	sharedWithStudent: false,
	updatedAtMillis: 1
});

function deferred<T>() {
	let resolve!: (value: T) => void;
	const promise = new Promise<T>((complete) => (resolve = complete));
	return { promise, resolve };
}

describe('StaffDocumentPageState', () => {
	it('loads subsequent pages without retaining duplicate boundary items', async () => {
		const loadPage = vi.fn<StaffDocumentPageLoader>(async () => ({
			items: [document('Document0001'), document('Document0002')],
			nextCursor: null
		}));
		const state = new StaffDocumentPageState(
			7,
			{ items: [document('Document0001')], nextCursor: 'next' },
			loadPage
		);

		await state.loadMore();

		expect(loadPage).toHaveBeenCalledWith({
			courseId: 7,
			sort: 'modified',
			direction: 'desc',
			cursor: 'next'
		});
		expect(state.items.map(({ id }) => id)).toEqual(['Document0001', 'Document0002']);
		expect(state.nextCursor).toBeNull();
	});

	it('resets paging when the student filter or server sort changes', async () => {
		const loadPage = vi.fn<StaffDocumentPageLoader>(async () => ({
			items: [],
			nextCursor: null
		}));
		const state = new StaffDocumentPageState(
			7,
			{ items: [document('Document0001')], nextCursor: 'next' },
			loadPage
		);

		await state.filterByStudent(42);
		await state.toggleSort('title');

		expect(loadPage).toHaveBeenNthCalledWith(1, {
			courseId: 7,
			studentId: 42,
			sort: 'modified',
			direction: 'desc'
		});
		expect(loadPage).toHaveBeenNthCalledWith(2, {
			courseId: 7,
			studentId: 42,
			sort: 'title',
			direction: 'asc'
		});
	});

	it('ignores a stale page after the filter changes', async () => {
		const oldPage = deferred<StaffDocumentPage>();
		const newPage = deferred<StaffDocumentPage>();
		const loadPage = vi
			.fn<StaffDocumentPageLoader>()
			.mockReturnValueOnce(oldPage.promise)
			.mockReturnValueOnce(newPage.promise);
		const state = new StaffDocumentPageState(
			7,
			{ items: [document('Document0001')], nextCursor: 'next' },
			loadPage
		);

		const loadingMore = state.loadMore();
		const filtering = state.filterByStudent(42);
		newPage.resolve({ items: [document('Document0042', 42)], nextCursor: null });
		await filtering;
		oldPage.resolve({ items: [document('Document0002')], nextCursor: null });
		await loadingMore;

		expect(state.items.map(({ id }) => id)).toEqual(['Document0042']);
		expect(state.loading).toBe(false);
	});

	it('retries the failed page and removes a confirmed deletion locally', async () => {
		const loadPage = vi
			.fn<StaffDocumentPageLoader>()
			.mockRejectedValueOnce(new Error('offline'))
			.mockResolvedValueOnce({ items: [document('Document0002')], nextCursor: null });
		const state = new StaffDocumentPageState(
			7,
			{ items: [document('Document0001')], nextCursor: 'next' },
			loadPage
		);

		await state.loadMore();
		expect(state.hasError).toBe(true);
		await state.retry();
		state.remove('Document0001');

		expect(loadPage).toHaveBeenLastCalledWith({
			courseId: 7,
			sort: 'modified',
			direction: 'desc',
			cursor: 'next'
		});
		expect(state.items.map(({ id }) => id)).toEqual(['Document0002']);
		expect(state.hasError).toBe(false);
	});
});
