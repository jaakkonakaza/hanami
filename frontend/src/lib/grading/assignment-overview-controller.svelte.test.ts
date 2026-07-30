import { afterEach, describe, expect, it, vi } from 'vitest';
import type { AssignmentOverviewPage } from './overview';
import { AssignmentOverviewController } from './assignment-overview-controller.svelte';

const page = (
	studentIds: number[],
	total = studentIds.length,
	nextCursor: string | null = null
): AssignmentOverviewPage => ({
	items: studentIds.map((studentId) => ({
		exerciseId: 8,
		exerciseTitle: 'Exercise',
		studentId,
		fullName: `Student ${studentId}`,
		languageTags: [],
		assigneeUserId: 4,
		assessmentStatus: null
	})),
	total,
	previousCursor: null,
	nextCursor
});

afterEach(() => vi.useRealTimers());

describe('AssignmentOverviewController', () => {
	it('queries search and status globally before paging', async () => {
		vi.useFakeTimers();
		const loadPage = vi.fn(async () => page([75], 1));
		const controller = new AssignmentOverviewController(page([1, 2], 75, 'next'), {
			courseId: 42,
			status: 'ALL',
			loadPage
		});

		controller.setStatus('READY');
		expect(controller.assignments).toEqual([]);
		expect(controller.queryLoading).toBe(true);
		await vi.waitFor(() => expect(loadPage).toHaveBeenCalledTimes(1));
		controller.setQuery('Student 75');
		expect(controller.assignments).toEqual([]);
		await vi.advanceTimersByTimeAsync(250);
		await vi.waitFor(() => expect(loadPage).toHaveBeenCalledTimes(2));

		expect(loadPage).toHaveBeenLastCalledWith({
			courseId: 42,
			cursor: null,
			search: 'Student 75',
			status: 'READY'
		});
		expect(controller.assignments[0]?.studentId).toBe(75);
		expect(controller.total).toBe(1);
	});

	it('appends the next server page without duplicates', async () => {
		const loadPage = vi.fn(async () => page([2, 3], 3));
		const controller = new AssignmentOverviewController(page([1, 2], 3, 'next'), {
			courseId: 42,
			status: 'ALL',
			loadPage
		});

		await controller.loadMore();

		expect(controller.assignments.map(({ studentId }) => studentId)).toEqual([1, 2, 3]);
		expect(loadPage).toHaveBeenCalledWith(
			expect.objectContaining({ cursor: 'next', status: 'ALL' })
		);
	});

	it('ignores a stale search and keeps stale rows hidden during debounce', async () => {
		vi.useFakeTimers();
		const pending = new Map<string, (value: AssignmentOverviewPage) => void>();
		const loadPage = vi.fn(
			({ search }: { search: string }) =>
				new Promise<AssignmentOverviewPage>((resolve) => pending.set(search, resolve))
		);
		const controller = new AssignmentOverviewController(page([1, 2], 75, 'next'), {
			courseId: 42,
			status: 'ALL',
			loadPage
		});

		controller.setQuery('old');
		expect(controller.assignments).toEqual([]);
		await vi.advanceTimersByTimeAsync(250);
		controller.setQuery('new');
		expect(controller.assignments).toEqual([]);
		await vi.advanceTimersByTimeAsync(250);
		pending.get('new')?.(page([75], 1));
		await vi.waitFor(() => expect(controller.assignments[0]?.studentId).toBe(75));
		pending.get('old')?.(page([2], 1));
		await Promise.resolve();

		expect(controller.assignments.map(({ studentId }) => studentId)).toEqual([75]);
	});

	it('distinguishes initial-query and load-more failures and retries each operation', async () => {
		const loadPage = vi
			.fn()
			.mockRejectedValueOnce(new Error('query failed'))
			.mockResolvedValueOnce(page([1], 2, 'next'))
			.mockRejectedValueOnce(new Error('next failed'))
			.mockResolvedValueOnce(page([2], 2));
		const controller = new AssignmentOverviewController(page([9], 1), {
			courseId: 42,
			status: 'ALL',
			loadPage
		});

		await controller.reload();
		expect(controller.queryFailed).toBe(true);
		expect(controller.loadMoreFailed).toBe(false);
		await controller.reload();
		expect(controller.assignments.map(({ studentId }) => studentId)).toEqual([1]);

		await controller.loadMore();
		expect(controller.loadMoreFailed).toBe(true);
		expect(controller.assignments.map(({ studentId }) => studentId)).toEqual([1]);
		await controller.loadMore();
		expect(controller.assignments.map(({ studentId }) => studentId)).toEqual([1, 2]);
	});
});
