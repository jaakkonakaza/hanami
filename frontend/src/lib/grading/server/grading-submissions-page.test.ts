import { describe, expect, it, vi } from 'vitest';
import type { Course } from '$lib/course/model/course';
import type { GradingQueue } from '$lib/grading/queue';
import { testCookies, testFetch, testRequestContext } from '$lib/server/test-fixtures';
import {
	GradingSubmissionsPageService,
	type GradingSubmissionsPageDependencies
} from './grading-submissions-page.server';

const course: Course = {
	id: 42,
	slug: 'course',
	name: 'Course',
	languages: ['en'],
	highlightLanguages: [],
	role: 'TEACHER',
	available: true
};

const ctx = {
	fetch: testFetch(async () => new Response()),
	cookies: testCookies('session'),
	...testRequestContext()
};

function emptyQueue(exerciseId: number): GradingQueue {
	return {
		exerciseId,
		exerciseName: 'Exercise',
		exerciseMaxPoints: 10,
		entries: [],
		summary: { total: 0, unassigned: 0, draft: 0, ready: 0, sent: 0 },
		filteredTotal: 0,
		graderUserIds: [],
		previousCursor: null,
		nextCursor: null
	};
}

function sentQueue(exerciseId: number): GradingQueue {
	return {
		exerciseId,
		exerciseName: 'Deleted rubric exercise',
		exerciseMaxPoints: 10,
		entries: [
			{
				studentId: 12,
				submissionId: 501,
				submissionTime: '2026-01-01T00:00:00Z',
				autoGrade: 8,
				submissionTags: [],
				languageTags: ['en'],
				claimedTagSlugs: [],
				assessmentStatus: 'SENT',
				assessmentPoints: 10,
				graderUserId: 20,
				members: [
					{
						id: 12,
						fullName: 'Student'
					}
				],
				assigneeUserId: 20,
				gradingMode: 'AUTOMATIC'
			}
		],
		summary: { total: 1, unassigned: 0, draft: 0, ready: 0, sent: 1 },
		filteredTotal: 1,
		graderUserIds: [20],
		previousCursor: null,
		nextCursor: null
	};
}

function dependencies(
	overrides: Partial<GradingSubmissionsPageDependencies> = {}
): GradingSubmissionsPageDependencies {
	return {
		loadCatalog: vi.fn(async () => [
			{
				id: 8,
				name: { en: 'Exercise' },
				weekName: { en: 'Week' },
				maxPoints: 10,
				rubric: {
					exerciseId: 8,
					title: 'Exercise',
					maxTotal: 10,
					revision: 1,
					updatedAtMillis: 1_752_600_000_000,
					type: 'points' as const,
					aggregation: 'sum' as const
				}
			}
		]),
		loadStaff: vi.fn(async () => []),
		loadQueue: vi.fn(async (_ctx, _courseId, exerciseId) => emptyQueue(exerciseId)),
		...overrides
	};
}

describe('GradingSubmissionsPageService', () => {
	it('loads only the fallback queue when the requested exercise is invalid', async () => {
		const deps = dependencies();
		const result = await new GradingSubmissionsPageService(deps).start(ctx, course, 999).page;

		expect(result.exerciseId).toBe(8);
		expect(result.exerciseOptions).toEqual([{ exerciseId: 8, title: 'Exercise' }]);
		expect(result.rubricMaxPoints).toBe(10);
		expect(deps.loadQueue).toHaveBeenCalledOnce();
		expect(deps.loadQueue).toHaveBeenCalledWith(ctx, 42, 8, {});
	});

	it('does not start a queue request when rubric loading fails', async () => {
		const deps = dependencies({
			loadCatalog: vi.fn(async () => Promise.reject(new Error('failed')))
		});
		const pending = new GradingSubmissionsPageService(deps).start(ctx, course, 8);

		await expect(pending.page).rejects.toThrow('failed');
		expect(deps.loadQueue).not.toHaveBeenCalled();
	});

	it('keeps the page pending while the selected queue loads', async () => {
		let resolveQueue!: (value: GradingQueue) => void;
		const queue = new Promise<GradingQueue>((resolve) => {
			resolveQueue = resolve;
		});
		const deps = dependencies({ loadQueue: vi.fn(() => queue) });
		const service = new GradingSubmissionsPageService(deps);
		const pending = service.start(ctx, course, 8);

		await vi.waitFor(() => expect(deps.loadQueue).toHaveBeenCalledOnce());
		resolveQueue(emptyQueue(8));
		await expect(pending.page).resolves.toMatchObject({ exerciseId: 8 });
	});

	it('selects any requested rubric from the exact exercise catalog', async () => {
		const requestedRubric = {
			exerciseId: 108,
			title: 'Later exercise',
			maxTotal: 10,
			revision: 2,
			updatedAtMillis: 1_752_600_000_001,
			type: 'points' as const,
			aggregation: 'sum' as const
		};
		const deps = dependencies({
			loadCatalog: vi.fn(async () => [
				{
					id: 8,
					name: { en: 'First' },
					weekName: { en: 'Week' },
					maxPoints: 10,
					rubric: {
						exerciseId: 8,
						title: 'First exercise',
						maxTotal: 10,
						revision: 1,
						updatedAtMillis: 1_752_600_000_000,
						type: 'points' as const,
						aggregation: 'sum' as const
					}
				},
				{
					id: 108,
					name: { en: 'Later' },
					weekName: { en: 'Week' },
					maxPoints: 10,
					rubric: requestedRubric
				}
			])
		});

		const result = await new GradingSubmissionsPageService(deps).start(ctx, course, 108).page;

		expect(result.exerciseId).toBe(108);
		expect(result.exerciseOptions).toEqual([
			{ exerciseId: 8, title: 'First' },
			{ exerciseId: 108, title: 'Later' }
		]);
		expect(result.rubricMaxPoints).toBe(10);
		expect(deps.loadQueue).toHaveBeenCalledWith(ctx, 42, 108, {});
	});

	it('defaults to the first current rubric when earlier catalog exercises have no rubric', async () => {
		const deps = dependencies({
			loadCatalog: vi.fn(async () => [
				{
					id: 108,
					name: { en: 'Deleted rubric' },
					weekName: { en: 'Week' },
					maxPoints: 10,
					rubric: null
				},
				{
					id: 8,
					name: { en: 'Current rubric' },
					weekName: { en: 'Week' },
					maxPoints: 10,
					rubric: {
						exerciseId: 8,
						title: 'Current rubric',
						maxTotal: 10,
						revision: 1,
						updatedAtMillis: 1_752_600_000_000,
						type: 'points' as const,
						aggregation: 'sum' as const
					}
				}
			])
		});

		const result = await new GradingSubmissionsPageService(deps).start(ctx, course, null).page;

		expect(result.exerciseId).toBe(8);
		expect(result.rubricMaxPoints).toBe(10);
		expect(deps.loadQueue).toHaveBeenCalledWith(ctx, 42, 8, {});
	});

	it('loads a SENT page for an explicitly requested catalog exercise without a current rubric', async () => {
		const deps = dependencies({
			loadCatalog: vi.fn(async () => [
				{
					id: 8,
					name: { en: 'Current rubric' },
					weekName: { en: 'Week' },
					maxPoints: 10,
					rubric: {
						exerciseId: 8,
						title: 'Current rubric',
						maxTotal: 10,
						revision: 1,
						updatedAtMillis: 1_752_600_000_000,
						type: 'points' as const,
						aggregation: 'sum' as const
					}
				},
				{
					id: 108,
					name: { en: 'Deleted rubric' },
					weekName: { en: 'Week' },
					maxPoints: 10,
					rubric: null
				}
			]),
			loadQueue: vi.fn(async (_ctx, _courseId, exerciseId) => sentQueue(exerciseId))
		});

		const result = await new GradingSubmissionsPageService(deps).start(ctx, course, 108).page;

		expect(result.exerciseId).toBe(108);
		expect(result.exerciseOptions).toEqual([
			{ exerciseId: 8, title: 'Current rubric' },
			{ exerciseId: 108, title: 'Deleted rubric' }
		]);
		expect(result.rubricMaxPoints).toBeNull();
		expect(result.queue?.entries).toEqual([
			expect.objectContaining({ assessmentStatus: 'SENT', assessmentPoints: 10 })
		]);
		expect(deps.loadQueue).toHaveBeenCalledWith(ctx, 42, 108, {});
	});
});
