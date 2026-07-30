import * as v from 'valibot';
import type { FetchContext } from '$lib/server/backend';
import {
	backendFailure,
	backendOperation,
	backendResponseError,
	createBackendClient,
	validateBackendData
} from '$lib/server/backend-client';
import {
	assessmentDraftSchema,
	assessmentRowSchema,
	type AssessmentDraft
} from '../assessment-schema';
import type { AssessmentSaveConflict, SaveAssessmentResult } from '../assessment-save';
import { parsePositiveRevision } from '$lib/http/revision';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
import { nonNegativeSafeIntegerSchema, positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import {
	boundedPageItems,
	boundedPageSchema,
	nullablePageCursor
} from '$lib/http/pagination-schema';
import { publishedAssessmentResult } from '../assessment-send-result';
import { assessmentRevisionSchema } from '../assessment-revision';
import {
	gradingCursorSchema,
	GRADING_PAGE_LIMIT,
	GRADING_PAGE_MAX_LIMIT,
	READY_ASSESSMENT_PAGE_LIMIT
} from '../grading-pagination';
import {
	MAX_GRADING_QUEUE_ENTRIES,
	MAX_GRADING_QUEUE_EXERCISE_NAME_CHARS,
	MAX_GRADING_QUEUE_LANGUAGE_TAGS,
	MAX_GRADING_QUEUE_MEMBERS,
	MAX_GRADING_QUEUE_MEMBER_NAME_CHARS,
	MAX_GRADING_QUEUE_TAGS,
	MAX_GRADING_QUEUE_TAG_SLUG_CHARS,
	MAX_GRADING_QUEUE_TIMESTAMP_CHARS
} from '../grading-limits';
import type { GradingQueueQuery } from '../queue';
import {
	getCoursesCourseIdGradingExerciseIdAssessmentsStudentId,
	getCoursesCourseIdGradingExerciseIdQueue,
	getCoursesCourseIdGradingExerciseIdQueueStudentId,
	getCoursesCourseIdGradingExerciseIdReady,
	postCoursesCourseIdGradingExerciseIdAssessmentsStudentIdSend,
	postCoursesCourseIdGradingExerciseIdAssignmentsAuto,
	putCoursesCourseIdGradingExerciseIdAssessmentsStudentId,
	putCoursesCourseIdGradingExerciseIdAssignments
} from '$lib/server/generated/backend-api';

const boundedPointsSchema = v.pipe(
	v.number(),
	v.finite(),
	v.safeInteger(),
	v.minValue(0),
	v.maxValue(MAX_GRADING_POINTS)
);
const tagSlugSchema = v.pipe(
	v.string(),
	v.maxLength(MAX_GRADING_QUEUE_TAG_SLUG_CHARS),
	v.regex(/^[a-z0-9][a-z0-9-]{0,49}$/)
);
const languageTagSchema = v.pipe(v.string(), v.regex(/^[a-z]{2,20}$/));

function hasUniqueValues<T>(values: readonly T[]): boolean {
	return new Set(values).size === values.length;
}

function uniqueArray<TSchema extends v.GenericSchema>(schema: TSchema, maxItems: number) {
	return v.pipe(
		v.array(schema),
		v.maxLength(maxItems),
		v.check(hasUniqueValues, 'Array items must be unique')
	);
}

const gradingQueueEntrySchema = v.pipe(
	v.strictObject({
		studentId: positiveSafeIntegerSchema,
		submissionId: v.nullable(positiveSafeIntegerSchema),
		submissionTime: v.nullable(
			v.pipe(v.string(), v.maxLength(MAX_GRADING_QUEUE_TIMESTAMP_CHARS), v.isoTimestamp())
		),
		autoGrade: v.nullable(boundedPointsSchema),
		submissionTags: uniqueArray(tagSlugSchema, MAX_GRADING_QUEUE_TAGS),
		languageTags: uniqueArray(languageTagSchema, MAX_GRADING_QUEUE_LANGUAGE_TAGS),
		claimedTagSlugs: uniqueArray(tagSlugSchema, MAX_GRADING_QUEUE_TAGS),
		assessmentStatus: v.nullable(v.picklist(['DRAFT', 'READY', 'SENT'])),
		assessmentPoints: v.nullable(boundedPointsSchema),
		graderUserId: v.nullable(positiveSafeIntegerSchema),
		members: v.pipe(
			v.array(
				v.strictObject({
					id: positiveSafeIntegerSchema,
					fullName: v.nullable(v.pipe(v.string(), v.maxLength(MAX_GRADING_QUEUE_MEMBER_NAME_CHARS)))
				})
			),
			v.minLength(1),
			v.maxLength(MAX_GRADING_QUEUE_MEMBERS)
		),
		assigneeUserId: v.nullable(positiveSafeIntegerSchema),
		gradingMode: v.picklist(['AUTOMATIC', 'MANUAL'])
	}),
	v.check(
		(entry) => hasUniqueValues(entry.members.map(({ id }) => id)),
		'Queue member IDs must be unique'
	),
	v.check(
		(entry) => entry.members.some(({ id }) => id === entry.studentId),
		'Queue members must include the primary student'
	)
);

const queueSummarySchema = v.pipe(
	v.strictObject({
		total: v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(MAX_GRADING_QUEUE_ENTRIES)),
		unassigned: v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(MAX_GRADING_QUEUE_ENTRIES)),
		draft: v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(MAX_GRADING_QUEUE_ENTRIES)),
		ready: v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(MAX_GRADING_QUEUE_ENTRIES)),
		sent: v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(MAX_GRADING_QUEUE_ENTRIES))
	}),
	v.check(
		({ total, unassigned, draft, ready, sent }) =>
			unassigned <= total && draft + ready + sent <= total,
		'Queue summary counts must be consistent with its total'
	)
);

const gradingQueueSchema = v.pipe(
	v.strictObject({
		exerciseId: positiveSafeIntegerSchema,
		exerciseName: v.pipe(
			v.string(),
			v.maxLength(MAX_GRADING_QUEUE_EXERCISE_NAME_CHARS),
			v.check((name) => name.trim().length > 0, 'Exercise name must not be blank')
		),
		exerciseMaxPoints: boundedPointsSchema,
		entries: boundedPageItems(gradingQueueEntrySchema, GRADING_PAGE_MAX_LIMIT),
		summary: queueSummarySchema,
		filteredTotal: v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(MAX_GRADING_QUEUE_ENTRIES)),
		graderUserIds: v.pipe(
			v.array(positiveSafeIntegerSchema),
			v.maxLength(MAX_GRADING_QUEUE_ENTRIES),
			v.check(hasUniqueValues, 'Grader user IDs must be unique')
		),
		previousCursor: nullablePageCursor(gradingCursorSchema),
		nextCursor: nullablePageCursor(gradingCursorSchema)
	}),
	v.check(
		({ entries }) => hasUniqueValues(entries.map(({ studentId }) => studentId)),
		'Queue entries must have unique student IDs'
	),
	v.check(
		({ entries, filteredTotal, summary }) =>
			entries.length <= filteredTotal && filteredTotal <= summary.total,
		'Filtered queue counts must be consistent with its entries and summary'
	),
	v.check(
		({ entries, graderUserIds }) =>
			entries.every(
				({ graderUserId }) => graderUserId === null || graderUserIds.includes(graderUserId)
			),
		'Queue entry grader IDs must appear in graderUserIds'
	)
);

const readyAssessmentPageSchema = boundedPageSchema(
	v.object({
		studentId: positiveSafeIntegerSchema,
		revision: assessmentRevisionSchema
	}),
	READY_ASSESSMENT_PAGE_LIMIT,
	positiveSafeIntegerSchema
);

export type ReadyAssessmentPage = v.InferOutput<typeof readyAssessmentPageSchema>;

export async function getGradingQueue(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number,
	query: GradingQueueQuery = {}
) {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdGradingExerciseIdQueue({
			client: createBackendClient(ctx),
			path: { courseId, exerciseId },
			query: {
				limit: GRADING_PAGE_LIMIT,
				cursor: query.cursor ?? undefined,
				search: query.search || undefined,
				assignee:
					query.assignee === undefined
						? undefined
						: typeof query.assignee === 'number'
							? String(query.assignee)
							: query.assignee,
				status: query.status,
				sort: query.sort,
				direction: query.direction,
				anchorStudentId: query.anchorStudentId ?? undefined,
				scope: query.scope
			}
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(gradingQueueSchema, data));
}

export async function getGradingQueueEntry(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number,
	studentId: number
) {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdGradingExerciseIdQueueStudentId({
			client: createBackendClient(ctx),
			path: { courseId, exerciseId, studentId }
		})
	);
	if (response.status === 404) return null;
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(gradingQueueEntrySchema, data));
}

export async function saveAssessment(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number,
	studentId: number,
	body: {
		assessment: AssessmentDraft;
		status: 'DRAFT' | 'READY';
		expectedRevision: string | null;
		acknowledgeRubricRevision: boolean;
	}
): Promise<SaveAssessmentResult> {
	const { error, response } = await backendOperation(
		putCoursesCourseIdGradingExerciseIdAssessmentsStudentId({
			client: createBackendClient(ctx),
			path: { courseId, exerciseId, studentId },
			body: { ...body, assessment: v.parse(assessmentDraftSchema, body.assessment) }
		})
	);
	if (!response.ok) {
		const failure = backendFailure(error, response);
		const conflictReason: AssessmentSaveConflict | null =
			failure.code === 'assessment_already_sent'
				? 'already-sent'
				: failure.code === 'assessment_sending'
					? 'sending'
					: failure.code === 'stale_assessment'
						? 'stale-assessment'
						: failure.code === 'stale_rubric'
							? 'stale-rubric'
							: failure.code === 'stale_course'
								? 'stale-course'
								: response.status === 403 && failure.code === 'forbidden'
									? 'another-grader'
									: null;
		return {
			success: false as const,
			conflictReason,
			retryable: response.status >= 500
		};
	}
	const revision = v.safeParse(
		assessmentRevisionSchema,
		response.headers.get('X-Assessment-Revision')
	);
	const rubricRevision = parsePositiveRevision(
		response.headers.get('X-Assessment-Rubric-Revision')
	);
	return revision.success
		? {
				success: true as const,
				revision: revision.output,
				rubricRevision: rubricRevision ?? undefined
			}
		: {
				success: false as const,
				retryable: true,
				conflictReason: null
			};
}

export async function getAssessment(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number,
	studentId: number
) {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdGradingExerciseIdAssessmentsStudentId({
			client: createBackendClient(ctx),
			path: { courseId, exerciseId, studentId }
		})
	);
	if (response.status === 404) return null;
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(assessmentRowSchema, data));
}

export async function getAssessmentAccess(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number,
	studentId: number
) {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdGradingExerciseIdAssessmentsStudentId({
			client: createBackendClient(ctx),
			path: { courseId, exerciseId, studentId }
		})
	);
	if (response.status === 403) return { assessment: null, lockedByOtherGrader: true };
	if (response.status === 404) return { assessment: null, lockedByOtherGrader: false };
	if (!data) throw backendResponseError(error, response);
	return {
		assessment: validateBackendData(response, () => v.parse(assessmentRowSchema, data)),
		lockedByOtherGrader: false
	};
}

export async function publishAssessment(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number,
	studentId: number,
	body: {
		feedbackHtml: string;
		assessmentRevision: string;
	}
) {
	const { data, error, response } = await backendOperation(
		postCoursesCourseIdGradingExerciseIdAssessmentsStudentIdSend({
			client: createBackendClient(ctx),
			path: { courseId, exerciseId, studentId },
			body
		})
	);
	return data
		? {
				ok: true as const,
				data: validateBackendData(response, () => publishedAssessmentResult(data))
			}
		: { ok: false as const, failure: backendFailure(error, response) };
}

export async function getReadyAssessmentPage(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number,
	afterStudentId: number | null
) {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdGradingExerciseIdReady({
			client: createBackendClient(ctx),
			path: { courseId, exerciseId },
			query: { afterStudentId: afterStudentId ?? undefined }
		})
	);
	return data
		? {
				ok: true as const,
				page: validateBackendData(response, () => v.parse(readyAssessmentPageSchema, data))
			}
		: { ok: false as const, failure: backendFailure(error, response) };
}

export async function updateAssignments(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number,
	changes: { studentId: number; assigneeUserId: number | null }[]
) {
	const { error, response } = await backendOperation(
		putCoursesCourseIdGradingExerciseIdAssignments({
			client: createBackendClient(ctx),
			path: { courseId, exerciseId },
			body: changes
		})
	);
	return response.ok
		? { success: true as const }
		: { success: false as const, failure: backendFailure(error, response) };
}

export async function autoAssign(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number,
	replaceExisting: boolean
) {
	const { data, error, response } = await backendOperation(
		postCoursesCourseIdGradingExerciseIdAssignmentsAuto({
			client: createBackendClient(ctx),
			path: { courseId, exerciseId },
			body: { replaceExisting }
		})
	);
	if (!data) {
		return {
			success: false as const,
			failure: backendFailure(error, response)
		};
	}
	return {
		success: true as const,
		changedCount: validateBackendData(response, () =>
			v.parse(v.object({ assignmentCount: nonNegativeSafeIntegerSchema }), data)
		).assignmentCount
	};
}
