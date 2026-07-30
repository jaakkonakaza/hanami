import { error, isHttpError, isRedirect } from '@sveltejs/kit';
import { courseLang, getCourseWeeks } from '$lib/course/course.server';
import type { Course } from '$lib/course/model/course';
import type { Me } from '$lib/auth/session';
import { rebaseAplusUrl } from '$lib/aplus/url';
import { courseWorkspaceNavbarBack } from '$lib/navbar/navbar';
import {
	gradingWorkspaceNavbarViewModel,
	type WorkspaceNavbarViewModel
} from '$lib/navbar/workspace-navbar';
import { requestContext, type FetchContext } from '$lib/server/backend';
import {
	preloadSubmission,
	REVIEW_FILE_PRELOAD_TIMEOUT_MS,
	type LoadedSubmission
} from '$lib/review/review-files.server';
import { getRubric } from './rubric-api.server';
import type { Week } from '$lib/course/model/progress';
import type { VersionedRubric } from '../rubric-model';
import type { ExerciseScope, GradingQueue, GradingQueueQuery } from '../queue';
import { submissionArchiveUrl, type InitialGradingStudent } from '../workspace';
import { queueEntryName } from '../queueEntry';
import { mountReady } from '../workspace-ui/workspace-mount';
import { getGradingQueue } from './grading-api.server';
import { loadGradingAssessment, submissionMeta } from './grading-student.server';
import type { GradingStudentData } from '../model/grading-student';
import {
	prepareStreamedRegion,
	settleStreamedRegion,
	streamedRegionOf,
	type StreamedRegionSource
} from '$lib/navigation/streamed-region';

/** The submission preload aborts itself at REVIEW_FILE_PRELOAD_TIMEOUT_MS, so this window only
 *  needs to cover the assessment fetch on top before the region streams instead of rendering. */
const INITIAL_STUDENT_SSR_GRACE_MS = REVIEW_FILE_PRELOAD_TIMEOUT_MS + 200;

type GradingWorkspaceLayout = {
	columnLeftPercent: number;
	filesPercent: number;
	asideWidth: number;
	rubricOpen: boolean;
	libraryOpen: boolean | null;
};

export type GradingWorkspaceDependencies = {
	loadRubric: (
		ctx: FetchContext,
		courseId: number,
		exerciseId: number
	) => Promise<VersionedRubric | null>;
	loadQueue: (
		ctx: FetchContext,
		courseId: number,
		exerciseId: number,
		query: GradingQueueQuery
	) => Promise<GradingQueue>;
	loadWeeks: (ctx: FetchContext, courseId: number, lang: string) => Promise<Week[]>;
	loadAssessment: (
		ctx: FetchContext,
		input: { courseId: number; exerciseId: number; studentId: number }
	) => Promise<Omit<GradingStudentData, 'submission'>>;
	preloadSubmission: typeof preloadSubmission;
};

export type GradingWorkspaceInput = {
	ctx: FetchContext;
	course: Course | null;
	aplusUrl: string | null;
	exerciseId: number;
	requestedStudentId: number | null;
	layout: GradingWorkspaceLayout;
	rubric?: VersionedRubric;
	/** The signed-in grader, so the switcher can tell their own assignments from everyone else's. */
	me: Me | null;
};

export type GradingWorkspaceRequest = Omit<GradingWorkspaceInput, 'ctx'>;

type LoadedAssessment = Promise<Omit<GradingStudentData, 'submission'>>;

function exerciseScope(
	weeks: Week[],
	exerciseId: number
): { scope: ExerciseScope; weeks: Week[] } | null {
	for (const week of weeks) {
		const assignment = week.assignments.find((candidate) => candidate.id === exerciseId);
		if (!assignment) continue;
		return {
			scope: {
				weekId: week.id,
				module: assignment.moduleName,
				submittableFileNames: assignment.submittableFileNames
			},
			weeks: [
				{
					...week,
					modules: [assignment.moduleName],
					assignments: week.assignments.filter(
						(candidate) => candidate.moduleName === assignment.moduleName
					)
				}
			]
		};
	}
	return null;
}

export class GradingWorkspaceService {
	constructor(private readonly dependencies: GradingWorkspaceDependencies) {}

	async load(input: GradingWorkspaceInput) {
		if (!input.course) {
			return {
				course: null,
				lang: 'en',
				currentRubric: null,
				currentRubricRevision: null,
				queue: null,
				scope: null,
				weeks: [] as Week[],
				initialStudent: streamedRegionOf<InitialGradingStudent | null>(null),
				layout: input.layout,
				aplusUrl: input.aplusUrl,
				me: input.me,
				hideCourseTabs: true
			};
		}

		const course = input.course;
		const lang = courseLang(course);
		const [currentRubric, queue, allWeeks] = await Promise.all([
			input.rubric ?? this.dependencies.loadRubric(input.ctx, course.id, input.exerciseId),
			this.dependencies.loadQueue(input.ctx, course.id, input.exerciseId, {
				scope: 'workspace',
				sort: 'student-id',
				direction: 'asc',
				anchorStudentId: input.requestedStudentId
			}),
			this.dependencies.loadWeeks(input.ctx, course.id, lang)
		]);

		const exercise = exerciseScope(allWeeks, input.exerciseId);
		const initialEntry =
			input.requestedStudentId === null
				? queue.entries[0]
				: (queue.entries.find((entry) => entry.studentId === input.requestedStudentId) ??
					error(404, 'Student is not in the grading queue'));
		const assessment: LoadedAssessment | null =
			initialEntry &&
			(!currentRubric || initialEntry.submissionId === null || exercise?.scope != null)
				? this.dependencies.loadAssessment(input.ctx, {
						courseId: course.id,
						exerciseId: input.exerciseId,
						studentId: initialEntry.studentId
					})
				: null;
		if (!currentRubric && !(await this.hasPublishedRubric(input.ctx, assessment))) {
			error(404, 'No rubric for this exercise');
		}

		const initialStudent: StreamedRegionSource<InitialGradingStudent | null> = !initialEntry
			? streamedRegionOf(null)
			: initialEntry.submissionId !== null && exercise?.scope == null
				? streamedRegionOf({ studentId: initialEntry.studentId, status: 'error' as const })
				: assessment
					? await prepareStreamedRegion(
							settleStreamedRegion(
								this.loadInitialStudent(
									{ ...input, course },
									initialEntry,
									exercise?.scope ?? null,
									assessment
								),
								{ region: 'grading-initial-student', requestId: input.ctx.requestId }
							),
							{ kind: 'grace', waitMs: INITIAL_STUDENT_SSR_GRACE_MS }
						)
					: streamedRegionOf(null);

		return {
			course,
			lang,
			currentRubric: currentRubric?.rubric ?? null,
			currentRubricRevision: currentRubric?.revision ?? null,
			queue,
			scope: exercise?.scope ?? null,
			weeks: exercise?.weeks ?? [],
			initialStudent,
			layout: input.layout,
			aplusUrl: input.aplusUrl,
			me: input.me,
			navbarBack: courseWorkspaceNavbarBack(course),
			hideCourseTabs: true
		};
	}

	/**
	 * A sent assessment carries the rubric it was published under, so its workspace still opens after
	 * the exercise rubric is deleted.
	 */
	private async hasPublishedRubric(
		ctx: FetchContext,
		assessment: LoadedAssessment | null
	): Promise<boolean> {
		if (!assessment) return false;
		const loaded = await assessment.catch((caught: unknown) => {
			if (isRedirect(caught) || isHttpError(caught) || ctx.signal.aborted) throw caught;
			return null;
		});
		const row = loaded?.assessment ?? null;
		return row?.status === 'SENT' && row.assessment.rubricSnapshot != null;
	}

	private async loadInitialStudent(
		input: GradingWorkspaceInput & { course: Course },
		entry: GradingQueue['entries'][number],
		scope: ExerciseScope | null,
		assessment: LoadedAssessment
	): Promise<InitialGradingStudent> {
		try {
			if (entry.submissionId === null) {
				return {
					studentId: entry.studentId,
					submissionId: null,
					status: 'ready',
					data: { ...(await assessment), submission: null },
					initialFiles: []
				};
			}
			if (!scope) {
				return { studentId: entry.studentId, status: 'error' };
			}
			const [assessmentData, loaded] = await Promise.all([
				assessment,
				this.dependencies.preloadSubmission(input.ctx, input.course, input.aplusUrl ?? '', {
					weekId: scope.weekId,
					module: scope.module,
					filename: scope.submittableFileNames[0] ?? 'submission',
					exerciseId: input.exerciseId,
					submissionId: entry.submissionId
				})
			]);
			return loaded
				? this.readyStudent(entry.studentId, entry.submissionId, assessmentData, loaded)
				: { studentId: entry.studentId, status: 'error' };
		} catch (caught) {
			if (isRedirect(caught) || isHttpError(caught) || input.ctx.signal.aborted) throw caught;
			return { studentId: entry.studentId, status: 'error' };
		}
	}

	private readyStudent(
		studentId: number,
		submissionId: number,
		assessment: Omit<GradingStudentData, 'submission'>,
		loaded: LoadedSubmission
	): InitialGradingStudent {
		return {
			studentId,
			submissionId,
			status: 'ready',
			data: {
				...assessment,
				submission: submissionMeta(loaded.submission, loaded.submissionTags, loaded.fileCount)
			},
			initialFiles: loaded.files
		};
	}
}

const gradingWorkspaceService = new GradingWorkspaceService({
	loadRubric: getRubric,
	loadQueue: getGradingQueue,
	loadWeeks: getCourseWeeks,
	loadAssessment: loadGradingAssessment,
	preloadSubmission
});

export type GradingWorkspaceData = Awaited<ReturnType<GradingWorkspaceService['load']>>;

export async function loadGradingWorkspace(input: GradingWorkspaceRequest) {
	return await gradingWorkspaceService.load({ ...input, ctx: requestContext() });
}

/**
 * The server-rendered navbar for a settled workspace region. Mirrors the initial values of the
 * live controller in GradingWorkspacePage so hydration takes over without the chrome changing.
 */
export function gradingWorkspaceNavbar(
	workspace: GradingWorkspaceData,
	aplusUrl: string | null,
	requestedStudentId: number | null
): WorkspaceNavbarViewModel | undefined {
	const { course, queue } = workspace;
	if (!course || !queue) return undefined;
	const entries = queue.entries;
	const index =
		requestedStudentId === null
			? 0
			: entries.findIndex((entry) => entry.studentId === requestedStudentId);
	const entry = index >= 0 ? entries[index] : undefined;
	if (!entry) {
		return gradingWorkspaceNavbarViewModel({
			studentState: 'empty',
			studentLabel: '',
			groupCount: 0,
			assessmentStatus: null,
			switchingStudent: false,
			canMovePrevious: false,
			canMoveNext: false,
			submissionArchiveUrl: null,
			submissionAplusUrl: null,
			submissionFeedback: null,
			toolsPending: false
		});
	}
	const region = workspace.initialStudent.result;
	const decision =
		region === null
			? null
			: mountReady(entry, {
					prepared: undefined,
					pageLoad: region.ok ? region.value : null
				});
	const mounted = decision?.kind === 'mount' ? decision.student : null;
	const submission = mounted?.status === 'ready' ? mounted.data.submission : null;
	return gradingWorkspaceNavbarViewModel({
		studentState: 'ready',
		studentLabel: queueEntryName(entry),
		groupCount: entry.members.length,
		assessmentStatus: entry.assessmentStatus,
		switchingStudent: false,
		canMovePrevious: index > 0 || queue.previousCursor !== null,
		canMoveNext: index < entries.length - 1 || queue.nextCursor !== null,
		submissionArchiveUrl: submissionArchiveUrl(course.slug, queue.exerciseId, entry, submission),
		submissionAplusUrl: submission?.htmlUrl
			? rebaseAplusUrl(aplusUrl ?? '', submission.htmlUrl)
			: null,
		submissionFeedback: submission?.autoFeedback?.trim() ? submission.autoFeedback : null,
		toolsPending: decision === null || decision.kind === 'load'
	});
}

export async function loadGradingWorkspaceRubric(courseId: number, exerciseId: number) {
	return await getRubric(requestContext(), courseId, exerciseId);
}
