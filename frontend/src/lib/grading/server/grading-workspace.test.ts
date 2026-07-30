import { describe, expect, it, vi } from 'vitest';
import type { Course } from '$lib/course/model/course';
import { testCookies, testFetch, testRequestContext } from '$lib/server/test-fixtures';
import type { Week } from '$lib/course/model/progress';
import { streamedRegionOutcome } from '$lib/navigation/streamed-region';
import type { GradingQueue } from '../queue';
import type { AssessmentRow } from '../assessment-schema';
import type { Rubric } from '../rubric-model';
import {
	GradingWorkspaceService,
	type GradingWorkspaceDependencies,
	type GradingWorkspaceInput
} from './grading-workspace.server';

const course: Course = {
	id: 42,
	slug: 'course',
	name: 'Course',
	languages: ['en'],
	highlightLanguages: [],
	role: 'TEACHER',
	available: true
};
const rubric: Rubric = { title: 'Assessment', type: 'points', aggregation: 'sum', categories: [] };
const queue: GradingQueue = {
	exerciseId: 8,
	exerciseName: 'Exercise',
	exerciseMaxPoints: 10,
	summary: { total: 1, unassigned: 1, draft: 0, ready: 0, sent: 0 },
	filteredTotal: 1,
	graderUserIds: [],
	previousCursor: null,
	nextCursor: null,
	entries: [
		{
			studentId: 7,
			submissionId: null,
			submissionTime: null,
			autoGrade: null,
			submissionTags: [],
			languageTags: [],
			claimedTagSlugs: [],
			assessmentStatus: null,
			assessmentPoints: null,
			graderUserId: null,
			members: [],
			assigneeUserId: null,
			gradingMode: 'AUTOMATIC'
		}
	]
};
const publishedSnapshot = {
	title: 'Published assessment',
	type: 'points' as const,
	aggregation: 'sum' as const,
	outputMaxPoints: null,
	columns: [],
	categories: [
		{ id: 'correctness', title: { en: 'Correctness' }, maxPoints: 10, levels: [], phrases: [] }
	]
};
const sentAssessment: AssessmentRow = {
	exerciseId: 8,
	studentId: 7,
	assessment: {
		rubricRevision: 3,
		rubricStructureHash: 'a'.repeat(64),
		rubricSnapshot: publishedSnapshot,
		submissionId: null,
		memberIds: [7],
		selections: {},
		fileAnnotations: {},
		sourceExcerpts: {},
		generalFeedback: '',
		staffNotes: '',
		feedbackLanguage: 'fi',
		finalGrade: null
	},
	status: 'SENT',
	graderUserId: 1,
	sentAtMillis: 1,
	sentByUserId: 1,
	revision: '00000000-0000-4000-8000-000000000005'
};
const weeks: Week[] = [
	{
		id: 2,
		name: { en: 'Week' },
		rawName: 'Week',
		modules: ['module', 'other'],
		points: 0,
		maxPoints: 10,
		assignments: [
			{
				id: 8,
				name: { en: 'Exercise' },
				moduleName: 'module',
				submittableFileNames: ['main.py'],
				points: 0,
				maxPoints: 10,
				submissionCount: 0,
				submissionsWithPoints: [],
				bestSubmissionId: null
			},
			{
				id: 9,
				name: { en: 'Sibling' },
				moduleName: 'module',
				submittableFileNames: [],
				points: 0,
				maxPoints: 0,
				submissionCount: 0,
				submissionsWithPoints: [],
				bestSubmissionId: null
			}
		],
		moduleFiles: {}
	}
];
const input: GradingWorkspaceInput = {
	ctx: {
		fetch: testFetch(async () => new Response()),
		cookies: testCookies('session'),
		...testRequestContext()
	},
	course,
	aplusUrl: 'https://plus.example',
	exerciseId: 8,
	requestedStudentId: 7,
	layout: {
		columnLeftPercent: 20,
		filesPercent: 35,
		asideWidth: 400,
		rubricOpen: true,
		libraryOpen: null
	},
	me: null
};

function dependencies(
	overrides: Partial<GradingWorkspaceDependencies> = {}
): GradingWorkspaceDependencies {
	return {
		loadRubric: vi.fn(async () => ({ rubric, revision: 42 })),
		loadQueue: vi.fn(async () => queue),
		loadWeeks: vi.fn(async () => weeks),
		loadAssessment: vi.fn(async () => ({ assessment: null, lockedByOtherGrader: false })),
		preloadSubmission: vi.fn(async () => null),
		...overrides
	};
}

describe('GradingWorkspaceService', () => {
	it('loads the requested queue entry and narrows the course tree to its module', async () => {
		const deps = dependencies();
		const result = await new GradingWorkspaceService(deps).load(input);

		expect(result.scope).toEqual({
			weekId: 2,
			module: 'module',
			submittableFileNames: ['main.py']
		});
		expect(result.weeks).toHaveLength(1);
		expect(result.weeks[0].modules).toEqual(['module']);
		expect(result.weeks[0].assignments.map((assignment) => assignment.id)).toEqual([8, 9]);
		expect(await streamedRegionOutcome(result.initialStudent)).toEqual({
			ok: true,
			value: {
				studentId: 7,
				submissionId: null,
				status: 'ready',
				data: { assessment: null, lockedByOtherGrader: false, submission: null },
				initialFiles: []
			}
		});
		expect(deps.loadRubric).toHaveBeenCalledOnce();
		expect(deps.loadQueue).toHaveBeenCalledOnce();
		expect(deps.loadQueue).toHaveBeenCalledWith(
			input.ctx,
			42,
			8,
			expect.objectContaining({
				scope: 'workspace',
				sort: 'student-id',
				anchorStudentId: 7
			})
		);
		expect(deps.loadWeeks).toHaveBeenCalledOnce();
	});

	it('rejects an explicit student that is not in its anchored queue page', async () => {
		const deps = dependencies({
			loadQueue: vi.fn(async () => ({ ...queue, entries: [] }))
		});

		await expect(new GradingWorkspaceService(deps).load(input)).rejects.toMatchObject({
			status: 404
		});
	});

	it('returns the unauthenticated shape without touching feature dependencies', async () => {
		const deps = dependencies();
		const result = await new GradingWorkspaceService(deps).load({ ...input, course: null });

		expect(result.course).toBeNull();
		expect(await streamedRegionOutcome(result.initialStudent)).toEqual({ ok: true, value: null });
		expect(deps.loadRubric).not.toHaveBeenCalled();
		expect(deps.loadQueue).not.toHaveBeenCalled();
		expect(deps.loadWeeks).not.toHaveBeenCalled();
	});

	it('keeps a deleted current rubric separate from a sent assessment snapshot', async () => {
		const deps = dependencies({
			loadRubric: vi.fn(async () => null),
			loadAssessment: vi.fn(async () => ({
				assessment: sentAssessment,
				lockedByOtherGrader: false
			}))
		});

		const result = await new GradingWorkspaceService(deps).load(input);

		expect(result.currentRubric).toBeNull();
		expect(result.currentRubricRevision).toBeNull();
		expect(await streamedRegionOutcome(result.initialStudent)).toMatchObject({
			ok: true,
			value: {
				studentId: 7,
				submissionId: null,
				status: 'ready',
				data: {
					assessment: {
						assessment: {
							rubricSnapshot: publishedSnapshot,
							feedbackLanguage: 'fi'
						}
					}
				}
			}
		});
		// The snapshot decision and the streamed region share one load of the row.
		expect(deps.loadAssessment).toHaveBeenCalledOnce();
	});

	it('refuses to open an unsent assessment whose exercise has no rubric', async () => {
		const deps = dependencies({ loadRubric: vi.fn(async () => null) });

		await expect(new GradingWorkspaceService(deps).load(input)).rejects.toMatchObject({
			status: 404
		});
	});

	it('does not start an assessment request when submission metadata cannot be resolved', async () => {
		const deps = dependencies({
			loadQueue: vi.fn(async () => ({
				...queue,
				entries: [{ ...queue.entries[0], submissionId: 99 }]
			})),
			loadWeeks: vi.fn(async () => []),
			loadAssessment: vi.fn(async () => {
				throw new Error('must not run');
			})
		});

		const result = await new GradingWorkspaceService(deps).load(input);

		expect(await streamedRegionOutcome(result.initialStudent)).toEqual({
			ok: true,
			value: { studentId: 7, status: 'error' }
		});
		expect(deps.loadAssessment).not.toHaveBeenCalled();
	});

	it('propagates request cancellation while loading the initial student', async () => {
		const controller = new AbortController();
		controller.abort();
		const cancelled = new DOMException('cancelled', 'AbortError');
		const deps = dependencies({ loadAssessment: vi.fn(async () => Promise.reject(cancelled)) });

		// The grace window awaits the initial student inside load, so cancellation surfaces there.
		await expect(
			new GradingWorkspaceService(deps).load({
				...input,
				ctx: { ...input.ctx, signal: controller.signal }
			})
		).rejects.toBe(cancelled);
	});
});

describe('grader identity', () => {
	it('carries the signed-in grader so the switcher can show their own assignments', async () => {
		const result = await new GradingWorkspaceService(dependencies()).load({
			...input,
			me: { userId: 5, username: 'andy', fullName: 'Andy', email: null }
		});

		// Without this the workspace filter compares assigneeUserId against null and hides every
		// student assigned to the assistant, leaving only unassigned ones.
		expect(result.me?.userId).toBe(5);
	});
});
