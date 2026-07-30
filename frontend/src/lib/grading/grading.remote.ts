import * as v from 'valibot';
import { command, query, requested } from '$app/server';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { assessmentDraftSchema } from './assessment-schema';
import { assessmentNeedsReconciliation } from './assessment-send-result';
import { gradingService } from './server/grading-service.server';
import type { SaveAssessmentResult } from './assessment-save';
import { assessmentRevisionSchema } from './assessment-revision';
import { gradingCursorSchema } from './grading-pagination';
import { MAX_GRADING_SEARCH_CHARS } from './grading-limits';

export type { AssessmentDraft, AssessmentRow, StoredAssessment } from './assessment-schema';

const assessmentRef = v.object({
	courseId: positiveSafeIntegerSchema,
	exerciseId: positiveSafeIntegerSchema,
	studentId: positiveSafeIntegerSchema
});

const assessmentPreview = v.object({
	courseId: positiveSafeIntegerSchema,
	exerciseId: positiveSafeIntegerSchema,
	studentId: v.nullable(positiveSafeIntegerSchema),
	assessment: assessmentDraftSchema
});

/** 'stored' publishes the row as listed (queue sends); an explicit revision publishes only if the
 * stored row still matches what the sender saw. */
const sendAssessmentInput = v.object({
	...assessmentRef.entries,
	assessmentRevision: v.union([v.literal('stored'), assessmentRevisionSchema])
});

export type { SaveAssessmentResult } from './assessment-save';

export const loadStudent = query(
	v.object({
		courseId: positiveSafeIntegerSchema,
		exerciseId: positiveSafeIntegerSchema,
		studentId: positiveSafeIntegerSchema,
		submissionId: v.nullable(positiveSafeIntegerSchema),
		weekId: positiveSafeIntegerSchema,
		module: v.string(),
		filename: v.string()
	}),
	(input) => gradingService.loadStudent(input)
);

export const loadGradingQueue = query(
	v.object({
		courseId: positiveSafeIntegerSchema,
		exerciseId: positiveSafeIntegerSchema,
		cursor: v.optional(v.nullable(gradingCursorSchema), null),
		search: v.optional(v.pipe(v.string(), v.maxLength(MAX_GRADING_SEARCH_CHARS)), ''),
		assignee: v.optional(
			v.union([v.literal('all'), v.literal('unassigned'), positiveSafeIntegerSchema]),
			'all'
		),
		status: v.optional(v.picklist(['ALL', 'NOT_STARTED', 'DRAFT', 'READY', 'SENT']), 'ALL'),
		sort: v.optional(
			v.picklist(['students', 'submission', 'points', 'assignee', 'status', 'student-id']),
			'students'
		),
		direction: v.optional(v.picklist(['asc', 'desc']), 'asc'),
		anchorStudentId: v.optional(v.nullable(positiveSafeIntegerSchema), null),
		scope: v.optional(v.picklist(['all', 'workspace']), 'all')
	}),
	(input) => gradingService.loadQueue(input)
);

export const loadGradingQueueEntry = query(assessmentRef, (input) =>
	gradingService.loadQueueEntry(input)
);

export const saveAssessment = command(
	v.object({
		courseId: positiveSafeIntegerSchema,
		exerciseId: positiveSafeIntegerSchema,
		studentId: positiveSafeIntegerSchema,
		assessment: assessmentDraftSchema,
		status: v.picklist(['DRAFT', 'READY']),
		expectedRevision: v.nullable(assessmentRevisionSchema),
		acknowledgeRubricRevision: v.boolean()
	}),
	async (input): Promise<SaveAssessmentResult> => {
		const result = await gradingService.save(input);
		if (result.success) await refreshRequestedGradingData();
		return result;
	}
);

/** A command rather than a query even though it only reads: a query argument travels in the URL, and
 *  this one carries every rubric selection's free text plus the SARIF annotations of every file. */
export const previewAssessment = command(assessmentPreview, (input) =>
	gradingService.preview(input)
);

export const sendAssessment = command(sendAssessmentInput, async (input) => {
	const result = await gradingService.send(input);
	if (result.status !== 'failed' || assessmentNeedsReconciliation(result)) {
		await refreshRequestedGradingData();
	}
	return result;
});

export const sendReadyPage = command(
	v.object({
		courseId: positiveSafeIntegerSchema,
		exerciseId: positiveSafeIntegerSchema,
		afterStudentId: v.nullable(positiveSafeIntegerSchema)
	}),
	async (input) => {
		const result = await gradingService.sendReadyPage(input);
		if (
			result.results.some((item) => item.status !== 'failed' || assessmentNeedsReconciliation(item))
		) {
			await refreshRequestedGradingData();
		}
		return result;
	}
);

async function refreshRequestedGradingData(): Promise<void> {
	await Promise.all([
		requested(loadGradingQueue, 4).refreshAll(),
		requested(loadStudent, 8).refreshAll()
	]);
}
