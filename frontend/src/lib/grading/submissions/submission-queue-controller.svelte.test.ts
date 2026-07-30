import { afterEach, describe, expect, it, vi } from 'vitest';
import type { GradingQueue, GradingQueueEntry } from '$lib/grading/queue';
import { ToastState } from '$lib/stores/toast.svelte';
import type { GradingSubmissionsPageData } from './submission-page';
import {
	SubmissionQueueController,
	type SubmissionQueueOperations
} from './submission-queue-controller.svelte';

vi.mock('$app/state', () => ({
	page: { url: new URL('http://localhost/course/grading/submissions') }
}));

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

function queue(
	studentIds: number[],
	options: {
		total?: number;
		filteredTotal?: number;
		ready?: number;
		nextCursor?: string | null;
		maxPoints?: number;
	} = {}
): GradingQueue {
	const total = options.total ?? 75;
	return {
		exerciseId: 8,
		exerciseName: 'Exercise',
		exerciseMaxPoints: options.maxPoints ?? 10,
		entries: studentIds.map(entry),
		summary: {
			total,
			unassigned: total,
			draft: 0,
			ready: options.ready ?? 0,
			sent: 0
		},
		filteredTotal: options.filteredTotal ?? total,
		graderUserIds: [],
		previousCursor: null,
		nextCursor: options.nextCursor ?? null
	};
}

function pageData(initial: GradingQueue): GradingSubmissionsPageData {
	return {
		course: { id: 42, slug: 'course', name: 'Course', role: 'TEACHER' },
		lang: 'en',
		exerciseOptions: [{ exerciseId: 8, title: 'Exercise' }],
		rubricMaxPoints: 10,
		staff: [],
		exerciseId: 8,
		queue: initial
	};
}

function operations(overrides: Partial<SubmissionQueueOperations> = {}): SubmissionQueueOperations {
	return {
		saveAssignments: vi.fn(async () => ({ success: true })),
		autoAssign: vi.fn(async () => ({ success: true })),
		loadQueue: vi.fn(async () => queue([1])),
		sendAssessment: vi.fn(async ({ studentId }) => ({
			studentId,
			status: 'recorded' as const,
			points: 5
		})),
		sendReadyPage: vi.fn(async () => ({ results: [], nextCursor: null, error: null })),
		...overrides
	};
}

function toast(): ToastState {
	return new ToastState();
}

function deferred<T>() {
	let resolve!: (value: T) => void;
	let reject!: (reason?: unknown) => void;
	const promise = new Promise<T>((resolvePromise, rejectPromise) => {
		resolve = resolvePromise;
		reject = rejectPromise;
	});
	return { promise, resolve, reject };
}

afterEach(() => vi.useRealTimers());

describe('SubmissionQueueController', () => {
	it('debounces and serializes the complete global query while clearing stale rows', async () => {
		vi.useFakeTimers();
		const loaded = queue([], { total: 75, filteredTotal: 0 });
		const loadQueue = vi.fn(async () => loaded);
		const controller = new SubmissionQueueController(
			pageData(queue([1, 2])),
			toast(),
			operations({ loadQueue })
		);
		controller.assigneeFilter = '17';
		controller.statusFilter = 'READY';
		controller.sortKey = 'points';
		controller.sortDirection = 'desc';

		controller.setQuery(' Ada ');

		expect(controller.entries).toEqual([]);
		expect(controller.queryLoading).toBe(true);
		expect(loadQueue).not.toHaveBeenCalled();
		await vi.advanceTimersByTimeAsync(249);
		expect(loadQueue).not.toHaveBeenCalled();
		await vi.advanceTimersByTimeAsync(1);
		await vi.waitFor(() => expect(controller.queryLoading).toBe(false));

		expect(loadQueue).toHaveBeenCalledWith({
			courseId: 42,
			exerciseId: 8,
			cursor: null,
			search: 'Ada',
			assignee: 17,
			status: 'READY',
			sort: 'points',
			direction: 'desc',
			scope: 'all'
		});
		expect(controller.summary.total).toBe(75);
		expect(controller.filteredTotal).toBe(0);
		expect(controller.entries).toEqual([]);
	});

	it('suppresses a stale query response during rapid typing', async () => {
		vi.useFakeTimers();
		const pending = new Map<string, ReturnType<typeof deferred<GradingQueue>>>();
		const loadQueue = vi.fn(({ search }: { search?: string }) => {
			const flight = deferred<GradingQueue>();
			pending.set(search ?? '', flight);
			return flight.promise;
		});
		const controller = new SubmissionQueueController(
			pageData(queue([1])),
			toast(),
			operations({ loadQueue })
		);

		controller.setQuery('old');
		await vi.advanceTimersByTimeAsync(250);
		controller.setQuery('new');
		await vi.advanceTimersByTimeAsync(250);
		pending.get('new')!.resolve(queue([75], { filteredTotal: 1 }));
		await vi.waitFor(() => expect(controller.entries[0]?.studentId).toBe(75));
		pending.get('old')!.resolve(queue([2], { filteredTotal: 1 }));
		await Promise.resolve();

		expect(controller.entries.map(({ studentId }) => studentId)).toEqual([75]);
	});

	it('deduplicates overlapping load-more rows and ignores a concurrent duplicate request', async () => {
		const flight = deferred<GradingQueue>();
		const loadQueue = vi.fn(() => flight.promise);
		const controller = new SubmissionQueueController(
			pageData(queue([1, 2], { nextCursor: 'next' })),
			toast(),
			operations({ loadQueue })
		);

		const first = controller.showMore();
		const duplicate = controller.showMore();
		expect(loadQueue).toHaveBeenCalledOnce();
		flight.resolve(queue([2, 3], { filteredTotal: 3 }));
		await Promise.all([first, duplicate]);

		expect(controller.entries.map(({ studentId }) => studentId)).toEqual([1, 2, 3]);
	});

	it('distinguishes a query failure from load-more failure and recovers through retry', async () => {
		const loadQueue = vi
			.fn()
			.mockRejectedValueOnce(new Error('offline'))
			.mockResolvedValueOnce(queue([75], { filteredTotal: 1 }));
		const controller = new SubmissionQueueController(
			pageData(queue([1])),
			toast(),
			operations({ loadQueue })
		);

		controller.setStatusFilter('SENT');
		await vi.waitFor(() => expect(controller.queryFailed).toBe(true));
		expect(controller.entries).toEqual([]);
		expect(controller.loadMoreFailed).toBe(false);

		controller.retryQuery();
		await vi.waitFor(() => expect(controller.entries[0]?.studentId).toBe(75));
		expect(controller.queryFailed).toBe(false);
		expect(loadQueue).toHaveBeenLastCalledWith(
			expect.objectContaining({ status: 'SENT', cursor: null })
		);
	});

	it('keeps batch sending busy until the queue reconciliation has completed', async () => {
		const reconciliation = deferred<GradingQueue>();
		const sendReadyPage = vi.fn(async () => ({
			results: [{ studentId: 1, status: 'recorded' as const, points: 5 }],
			nextCursor: null,
			error: null
		}));
		const loadQueue = vi.fn(() => reconciliation.promise);
		const controller = new SubmissionQueueController(
			pageData(queue([1], { ready: 1 })),
			toast(),
			operations({ loadQueue, sendReadyPage })
		);

		const sending = controller.sendReady();
		await vi.waitFor(() => expect(loadQueue).toHaveBeenCalledOnce());
		expect(controller.sendingAll).toBe(true);
		expect(controller.interactionBusy).toBe(true);
		await controller.sendReady();
		expect(sendReadyPage).toHaveBeenCalledOnce();

		reconciliation.resolve(queue([1], { ready: 0 }));
		await sending;
		expect(controller.sendingAll).toBe(false);
		expect(controller.interactionBusy).toBe(false);
	});

	it('recovers from a zero-match query when the search is cleared', async () => {
		vi.useFakeTimers();
		const loadQueue = vi
			.fn()
			.mockResolvedValueOnce(queue([], { total: 75, filteredTotal: 0 }))
			.mockResolvedValueOnce(queue([1, 2], { total: 75, filteredTotal: 75 }));
		const controller = new SubmissionQueueController(
			pageData(queue([1, 2])),
			toast(),
			operations({ loadQueue })
		);

		controller.setQuery('missing');
		await vi.advanceTimersByTimeAsync(250);
		await vi.waitFor(() => expect(controller.queryLoading).toBe(false));
		expect(controller.summary.total).toBe(75);
		expect(controller.filteredTotal).toBe(0);

		controller.setQuery('');
		expect(controller.entries).toEqual([]);
		await vi.advanceTimersByTimeAsync(250);
		await vi.waitFor(() => expect(controller.entries).toHaveLength(2));
		expect(controller.filteredTotal).toBe(75);
	});

	it('updates the A+ maximum from every authoritative queue page', async () => {
		const controller = new SubmissionQueueController(
			pageData(queue([1], { maxPoints: 10 })),
			toast(),
			operations({ loadQueue: vi.fn(async () => queue([1], { maxPoints: 20 })) })
		);

		await controller.reload();

		expect(controller.aplusMaxPoints).toBe(20);
	});
});
