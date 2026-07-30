import { afterEach, describe, expect, it, vi } from 'vitest';
import type { GradingQueue, GradingQueueEntry } from '$lib/grading/queue';
import { WorkspaceQueueController } from './workspace-queue-controller.svelte';

const entry = (studentId: number): GradingQueueEntry => ({
	studentId,
	submissionId: studentId + 100,
	submissionTime: null,
	autoGrade: null,
	submissionTags: [],
	languageTags: [],
	claimedTagSlugs: [],
	assessmentStatus: null,
	assessmentPoints: null,
	graderUserId: null,
	members: [
		{
			id: studentId,
			fullName: `Student ${studentId}`
		}
	],
	assigneeUserId: null,
	gradingMode: 'AUTOMATIC'
});

const queue = (
	studentIds: number[],
	previousCursor: string | null = null,
	nextCursor: string | null = null
): GradingQueue => ({
	exerciseId: 8,
	exerciseName: 'Exercise',
	exerciseMaxPoints: 10,
	entries: studentIds.map(entry),
	summary: { total: 75, unassigned: 75, draft: 0, ready: 0, sent: 0 },
	filteredTotal: 75,
	graderUserIds: [],
	previousCursor,
	nextCursor
});

afterEach(() => vi.useRealTimers());

describe('WorkspaceQueueController', () => {
	it('extends both sides of an anchored page with the same authorized query', async () => {
		const loadQueue = vi
			.fn()
			.mockResolvedValueOnce(queue([1, 2], null, 'to-current'))
			.mockResolvedValueOnce(queue([5, 6], 'to-current', null));
		const controller = new WorkspaceQueueController(queue([3, 4], 'previous', 'next'), {
			courseId: 42,
			exerciseId: 8,
			anchorStudentId: 4,
			loadQueue
		});

		expect(await controller.extend('previous')).toBe(true);
		expect(await controller.extend('next')).toBe(true);

		expect(controller.entries.map(({ studentId }) => studentId)).toEqual([1, 2, 3, 4, 5, 6]);
		expect(loadQueue).toHaveBeenNthCalledWith(
			1,
			expect.objectContaining({
				cursor: 'previous',
				anchorStudentId: 4,
				scope: 'workspace',
				sort: 'student-id'
			})
		);
		expect(loadQueue).toHaveBeenNthCalledWith(
			2,
			expect.objectContaining({ cursor: 'next', anchorStudentId: 4, scope: 'workspace' })
		);
	});

	it('anchors a student outside the loaded page', async () => {
		const loadQueue = vi.fn(async () => queue([71, 72, 73, 74, 75], 'previous', null));
		const controller = new WorkspaceQueueController(queue([1, 2], null, 'next'), {
			courseId: 42,
			exerciseId: 8,
			anchorStudentId: null,
			loadQueue
		});

		const prepared = await controller.prepareAnchor(75);
		expect(prepared?.index).toBe(4);
		expect(controller.entries.map(({ studentId }) => studentId)).toEqual([1, 2]);
		expect(controller.commitAnchor(prepared!)).toBe(4);
		expect(controller.entries.map(({ studentId }) => studentId)).toEqual([71, 72, 73, 74, 75]);
		expect(loadQueue).toHaveBeenCalledWith(
			expect.objectContaining({ anchorStudentId: 75, scope: 'workspace' })
		);
	});

	it('loads every page of a broad server-side search', async () => {
		vi.useFakeTimers();
		const first = queue(
			Array.from({ length: 50 }, (_, index) => index + 1),
			null,
			'search-next'
		);
		const second = queue(
			Array.from({ length: 25 }, (_, index) => index + 51),
			'search-previous',
			null
		);
		const loadQueue = vi.fn().mockResolvedValueOnce(first).mockResolvedValueOnce(second);
		const controller = new WorkspaceQueueController(queue([1]), {
			courseId: 42,
			exerciseId: 8,
			anchorStudentId: null,
			loadQueue
		});

		controller.setSearch('Student');
		expect(controller.searching).toBe(true);
		expect(controller.searchEntries).toEqual([]);
		await vi.advanceTimersByTimeAsync(200);
		await vi.waitFor(() => expect(controller.searchEntries).toHaveLength(50));
		await controller.loadMoreSearch();

		expect(controller.searchEntries).toHaveLength(75);
		expect(controller.searchEntries.at(-1)?.studentId).toBe(75);
		expect(loadQueue).toHaveBeenLastCalledWith(
			expect.objectContaining({ cursor: 'search-next', search: 'Student' })
		);
	});

	it('distinguishes a failed search from zero matches and can retry', async () => {
		vi.useFakeTimers();
		const loadQueue = vi
			.fn()
			.mockRejectedValueOnce(new Error('offline'))
			.mockResolvedValueOnce(queue([75]));
		const controller = new WorkspaceQueueController(queue([1]), {
			courseId: 42,
			exerciseId: 8,
			anchorStudentId: null,
			loadQueue
		});

		controller.setSearch('Student 75');
		await vi.advanceTimersByTimeAsync(200);
		await vi.waitFor(() => expect(controller.searchFailed).toBe(true));
		expect(controller.searchEntries).toEqual([]);
		controller.retrySearch();
		await vi.waitFor(() => expect(controller.searchEntries[0]?.studentId).toBe(75));

		expect(controller.searchFailed).toBe(false);
	});

	it('updates global status counts and any matching search row exactly', () => {
		const initial = queue([1]);
		initial.entries[0] = { ...initial.entries[0], assessmentStatus: 'DRAFT' };
		initial.summary = { ...initial.summary, draft: 1, ready: 0, sent: 0 };
		const controller = new WorkspaceQueueController(initial, {
			courseId: 42,
			exerciseId: 8,
			anchorStudentId: null,
			loadQueue: vi.fn()
		});
		controller.searchEntries = [{ ...initial.entries[0] }];

		controller.updateEntry(1, { assessmentStatus: 'READY', assessmentPoints: 8 });
		expect(controller.summary).toMatchObject({ draft: 0, ready: 1, sent: 0 });
		expect(controller.searchEntries[0]).toMatchObject({
			assessmentStatus: 'READY',
			assessmentPoints: 8
		});
		controller.updateEntry(1, { assessmentStatus: 'SENT', assessmentPoints: 8 });
		expect(controller.summary).toMatchObject({ draft: 0, ready: 0, sent: 1 });
	});

	it('yields a refresh to an in-flight interactive load and recovers loadingPage', async () => {
		const pending: Array<(value: GradingQueue) => void> = [];
		const loadQueue = vi.fn(() => new Promise<GradingQueue>((resolve) => pending.push(resolve)));
		const controller = new WorkspaceQueueController(queue([3, 4], null, 'next'), {
			courseId: 42,
			exerciseId: 8,
			anchorStudentId: 3,
			loadQueue
		});

		const extending = controller.extend('next');
		expect(controller.loadingPage).toBe(true);
		await controller.refresh(3);
		expect(loadQueue).toHaveBeenCalledTimes(1);

		pending[0](queue([5, 6], 'to-current', null));
		await expect(extending).resolves.toBe(true);
		expect(controller.loadingPage).toBe(false);
		expect(controller.entries.map(({ studentId }) => studentId)).toEqual([3, 4, 5, 6]);

		const refreshing = controller.refresh(3);
		pending[1](queue([3, 4]));
		await refreshing;
		expect(controller.entries.map(({ studentId }) => studentId)).toEqual([3, 4]);
		expect(controller.loadingPage).toBe(false);
	});

	it('discards a refresh that an interactive load overtakes mid-flight', async () => {
		let resolveRefresh!: (value: GradingQueue) => void;
		const loadQueue = vi
			.fn()
			.mockImplementationOnce(
				() => new Promise<GradingQueue>((resolve) => (resolveRefresh = resolve))
			)
			.mockResolvedValueOnce(queue([5, 6], 'to-current', null));
		const controller = new WorkspaceQueueController(queue([3, 4], null, 'next'), {
			courseId: 42,
			exerciseId: 8,
			anchorStudentId: 3,
			loadQueue
		});

		const refreshing = controller.refresh(3);
		expect(controller.loadingPage).toBe(false);
		expect(await controller.extend('next')).toBe(true);

		resolveRefresh(queue([99]));
		await refreshing;
		expect(controller.entries.map(({ studentId }) => studentId)).toEqual([3, 4, 5, 6]);
		expect(controller.loadingPage).toBe(false);
	});

	it('ignores a stale global search result', async () => {
		vi.useFakeTimers();
		const pending = new Map<string, (value: GradingQueue) => void>();
		const loadQueue = vi.fn(
			(input: { search?: string }) =>
				new Promise<GradingQueue>((resolve) => pending.set(input.search ?? '', resolve))
		);
		const controller = new WorkspaceQueueController(queue([1]), {
			courseId: 42,
			exerciseId: 8,
			anchorStudentId: null,
			loadQueue
		});

		controller.setSearch('old');
		await vi.advanceTimersByTimeAsync(200);
		controller.setSearch('new');
		await vi.advanceTimersByTimeAsync(200);
		pending.get('new')?.(queue([75]));
		await vi.waitFor(() => expect(controller.searchEntries[0]?.studentId).toBe(75));
		pending.get('old')?.(queue([2]));
		await Promise.resolve();

		expect(controller.searchEntries.map(({ studentId }) => studentId)).toEqual([75]);
		expect(loadQueue).toHaveBeenCalledWith(
			expect.objectContaining({ search: 'new', scope: 'workspace' })
		);
	});
});
