import { isHttpError, isRedirect } from '@sveltejs/kit';
import {
	alreadyRecordedAssessmentResult,
	failedAssessmentResult,
	type AssessmentSendFailureKind,
	type AssessmentSendResult
} from '../assessment-send-result';
import type { AssessmentDraft, AssessmentRow, StoredAssessment } from '../assessment-schema';
import type { SaveAssessmentInput, SaveAssessmentResult } from '../assessment-save';
import type { GradingQueue, GradingQueueQuery } from '../queue';
import { totalPoints } from '../rubric';
import type { Rubric, VersionedRubric } from '../rubric-model';
import { requestContext, type FetchContext } from '$lib/server/backend';
import { getCourse } from '$lib/course/course.server';
import type { Course } from '$lib/course/model/course';
import { getRubric as getVersionedRubric } from './rubric-api.server';
import {
	getAssessment,
	getGradingQueue,
	getGradingQueueEntry,
	getReadyAssessmentPage,
	publishAssessment,
	saveAssessment,
	type ReadyAssessmentPage
} from './grading-api.server';
import { loadGradingStudent } from './grading-student.server';
import type { GradingStudentData, GradingStudentInput } from '../model/grading-student';
import type { LoadedFile } from '$lib/review/review-files';
import type { SanitizedHtml } from '$lib/html/sanitized-html';
import type { RequestFailure } from '$lib/http/request-failure';
import { renderAssessmentFeedback } from './assessment-feedback-renderer.server';
import { MAX_PUBLISHED_FEEDBACK_CHARS } from '../grading-limits';

export type LoadStudentInput = GradingStudentInput & {
	weekId: number;
	module: string;
	filename: string;
};

export type LoadQueueInput = GradingQueueQuery & {
	courseId: number;
	exerciseId: number;
};

export type LoadQueueEntryInput = {
	courseId: number;
	exerciseId: number;
	studentId: number;
};

export type AssessmentReference = {
	courseId: number;
	exerciseId: number;
	studentId: number;
};

export type SendAssessmentInput = AssessmentReference & {
	assessmentRevision: string | 'stored';
};

export type AssessmentPreviewInput = {
	courseId: number;
	exerciseId: number;
	studentId: number | null;
	assessment: AssessmentDraft;
};

export type SendReadyAssessmentPageInput = {
	courseId: number;
	exerciseId: number;
	afterStudentId: number | null;
};

export type GradingServiceDependencies = {
	context: () => FetchContext;
	getCourse: (ctx: FetchContext, courseId: number) => Promise<{ course: Course; aplusUrl: string }>;
	getRubric: (
		ctx: FetchContext,
		courseId: number,
		exerciseId: number
	) => Promise<VersionedRubric | null>;
	loadStudent: (
		ctx: FetchContext,
		course: Course,
		aplusUrl: string,
		input: LoadStudentInput
	) => Promise<GradingStudentData & { initialFiles: LoadedFile[] }>;
	getQueue: (
		ctx: FetchContext,
		courseId: number,
		exerciseId: number,
		query: GradingQueueQuery
	) => Promise<GradingQueue>;
	getQueueEntry: typeof getGradingQueueEntry;
	saveAssessment: (
		ctx: FetchContext,
		courseId: number,
		exerciseId: number,
		studentId: number,
		body: Omit<SaveAssessmentInput, 'courseId' | 'exerciseId' | 'studentId'>
	) => Promise<SaveAssessmentResult>;
	getAssessment: (
		ctx: FetchContext,
		courseId: number,
		exerciseId: number,
		studentId: number
	) => Promise<AssessmentRow | null>;
	getReadyAssessmentPage: (
		ctx: FetchContext,
		courseId: number,
		exerciseId: number,
		afterStudentId: number | null
	) => Promise<{ ok: true; page: ReadyAssessmentPage } | { ok: false; failure: RequestFailure }>;
	publishAssessment: typeof publishAssessment;
	renderFeedback: (
		rubric: Rubric,
		assessment: AssessmentDraft | StoredAssessment,
		lang: string,
		colorScheme: 'email' | 'light-dark'
	) => Promise<SanitizedHtml>;
};

const dependencies: GradingServiceDependencies = {
	context: requestContext,
	getCourse,
	getRubric: getVersionedRubric,
	loadStudent: loadGradingStudent,
	getQueue: getGradingQueue,
	getQueueEntry: getGradingQueueEntry,
	saveAssessment,
	getAssessment,
	getReadyAssessmentPage,
	publishAssessment,
	renderFeedback: renderAssessmentFeedback
};

export class GradingService {
	constructor(private readonly dependencies: GradingServiceDependencies) {}

	async loadStudent(
		input: LoadStudentInput
	): Promise<GradingStudentData & { initialFiles: LoadedFile[] }> {
		const ctx = this.dependencies.context();
		const { course, aplusUrl } = await this.dependencies.getCourse(ctx, input.courseId);
		return await this.dependencies.loadStudent(ctx, course, aplusUrl, input);
	}

	async loadQueue(input: LoadQueueInput): Promise<GradingQueue> {
		return await this.dependencies.getQueue(
			this.dependencies.context(),
			input.courseId,
			input.exerciseId,
			input
		);
	}

	async loadQueueEntry(input: LoadQueueEntryInput) {
		return await this.dependencies.getQueueEntry(
			this.dependencies.context(),
			input.courseId,
			input.exerciseId,
			input.studentId
		);
	}

	async save(input: SaveAssessmentInput): Promise<SaveAssessmentResult> {
		const ctx = this.dependencies.context();
		if (input.status === 'READY') {
			const current = await this.dependencies.getRubric(ctx, input.courseId, input.exerciseId);
			if (
				current !== null &&
				current.revision === input.assessment.rubricRevision &&
				input.assessment.feedbackLanguage
			) {
				const feedbackHtml = await this.dependencies.renderFeedback(
					current.rubric,
					input.assessment,
					input.assessment.feedbackLanguage,
					'email'
				);
				if (feedbackTooLarge(feedbackHtml)) {
					return {
						success: false,
						retryable: false,
						conflictReason: null,
						failureReason: 'feedback-too-large'
					};
				}
			}
		}
		return await this.dependencies.saveAssessment(
			ctx,
			input.courseId,
			input.exerciseId,
			input.studentId,
			{
				assessment: input.assessment,
				status: input.status,
				expectedRevision: input.expectedRevision,
				acknowledgeRubricRevision: input.acknowledgeRubricRevision
			}
		);
	}

	async preview(input: AssessmentPreviewInput): Promise<{ html: SanitizedHtml; points: number }> {
		const rubric = await this.previewRubric(input);
		if (!rubric) throw new Error('Rubric not found');
		return {
			html: await this.dependencies.renderFeedback(
				rubric,
				input.assessment,
				requiredFeedbackLanguage(input.assessment),
				'light-dark'
			),
			points: totalPoints(
				rubric,
				input.assessment.selections,
				input.assessment.fileAnnotations,
				input.assessment.finalGrade
			)
		};
	}

	/** A SENT assessment renders against the rubric it was published under, not the current one. */
	private async previewRubric(input: AssessmentPreviewInput): Promise<Rubric | null> {
		const ctx = this.dependencies.context();
		const requestedRevision = input.assessment.rubricRevision ?? null;
		if (input.studentId !== null) {
			const row = await this.loadAssessment(ctx, {
				...input,
				studentId: input.studentId
			});
			if (row?.status === 'SENT' && row.assessment.rubricSnapshot) {
				return row.assessment.rubricSnapshot;
			}
			if (row?.assessment.rubricRevision === requestedRevision && row.assessment.rubricSnapshot) {
				return row.assessment.rubricSnapshot;
			}
		}
		const current = await this.dependencies.getRubric(ctx, input.courseId, input.exerciseId);
		if (current === null) return null;
		if (requestedRevision === null || current.revision !== requestedRevision) {
			throw new Error('Rubric changed after the preview was requested');
		}
		return current.rubric;
	}

	async send(input: SendAssessmentInput): Promise<AssessmentSendResult> {
		const ctx = this.dependencies.context();
		const row = await this.loadAssessment(ctx, input);
		if (!row) {
			return failedAssessmentResult(input.studentId, 'Assessment not found', 'stale-assessment');
		}
		if (row.status === 'SENT') return alreadyRecordedAssessmentResult(input.studentId);
		if (row.status !== 'READY') {
			return failedAssessmentResult(
				input.studentId,
				'Assessment is not ready for publication',
				'not-ready'
			);
		}
		if (input.assessmentRevision !== 'stored' && row.revision !== input.assessmentRevision) {
			return failedAssessmentResult(
				input.studentId,
				'Assessment changed after it was loaded',
				'stale-assessment'
			);
		}
		let feedbackHtml: SanitizedHtml;
		try {
			feedbackHtml = await this.renderAssessment(row);
			if (feedbackTooLarge(feedbackHtml)) {
				return failedAssessmentResult(
					row.studentId,
					'Rendered feedback is too large to publish to A+'
				);
			}
		} catch (error) {
			rethrowRequestControlFlow(error, ctx);
			return failedAssessmentResult(input.studentId, 'Feedback could not be rendered');
		}
		try {
			return await this.publish(ctx, input.courseId, input.exerciseId, row, feedbackHtml);
		} catch (error) {
			rethrowRequestControlFlow(error, ctx);
			return failedAssessmentResult(
				row.studentId,
				'Publication outcome could not be confirmed',
				'transport-uncertain'
			);
		}
	}

	async sendReadyPage(input: SendReadyAssessmentPageInput): Promise<{
		results: AssessmentSendResult[];
		nextCursor: number | null;
		error: string | null;
	}> {
		const ctx = this.dependencies.context();
		const results: AssessmentSendResult[] = [];
		const ready = await this.dependencies.getReadyAssessmentPage(
			ctx,
			input.courseId,
			input.exerciseId,
			input.afterStudentId
		);
		if (!ready.ok) {
			return {
				results,
				nextCursor: null,
				error: ready.failure.detail ?? ready.failure.code
			};
		}
		for (const reference of ready.page.items) {
			const row = await this.dependencies.getAssessment(
				ctx,
				input.courseId,
				input.exerciseId,
				reference.studentId
			);
			if (!row || row.status !== 'READY' || row.revision !== reference.revision) {
				results.push(
					row?.status === 'SENT'
						? alreadyRecordedAssessmentResult(reference.studentId)
						: failedAssessmentResult(
								reference.studentId,
								'Assessment changed after the ready list was loaded',
								row && row.status !== 'READY' ? 'not-ready' : 'stale-assessment'
							)
				);
				continue;
			}
			let feedbackHtml: SanitizedHtml;
			try {
				feedbackHtml = await this.renderAssessment(row);
				if (feedbackTooLarge(feedbackHtml)) {
					results.push(
						failedAssessmentResult(row.studentId, 'Rendered feedback is too large to publish to A+')
					);
					continue;
				}
			} catch (error) {
				rethrowRequestControlFlow(error, ctx);
				results.push(failedAssessmentResult(row.studentId, 'Feedback could not be rendered'));
				continue;
			}
			try {
				results.push(await this.publish(ctx, input.courseId, input.exerciseId, row, feedbackHtml));
			} catch (error) {
				rethrowRequestControlFlow(error, ctx);
				results.push(
					failedAssessmentResult(
						row.studentId,
						'Publication outcome could not be confirmed',
						'transport-uncertain'
					)
				);
			}
		}
		const nextCursor = ready.page.nextCursor;
		if (
			nextCursor !== null &&
			input.afterStudentId !== null &&
			nextCursor <= input.afterStudentId
		) {
			return {
				results,
				nextCursor: null,
				error: 'Invalid ready-assessment pagination cursor'
			};
		}
		return { results, nextCursor, error: null };
	}

	private async loadAssessment(
		ctx: FetchContext,
		input: Pick<AssessmentReference, 'courseId' | 'exerciseId' | 'studentId'>
	): Promise<AssessmentRow | null> {
		return await this.dependencies.getAssessment(
			ctx,
			input.courseId,
			input.exerciseId,
			input.studentId
		);
	}

	/** Staff notes stay in Hanami: only the student-facing feedback is rendered for publication. */
	private async renderAssessment(row: AssessmentRow): Promise<SanitizedHtml> {
		const publishedRubric = row.assessment.rubricSnapshot;
		if (!publishedRubric) throw new Error('Assessment has no rubric snapshot');
		return await this.dependencies.renderFeedback(
			publishedRubric,
			row.assessment,
			requiredFeedbackLanguage(row.assessment),
			'email'
		);
	}

	private async publish(
		ctx: FetchContext,
		courseId: number,
		exerciseId: number,
		row: AssessmentRow,
		feedbackHtml: string
	): Promise<AssessmentSendResult> {
		const result = await this.dependencies.publishAssessment(
			ctx,
			courseId,
			exerciseId,
			row.studentId,
			{ feedbackHtml, assessmentRevision: row.revision }
		);
		if (!result.ok && result.failure.code === 'assessment_already_sent') {
			return alreadyRecordedAssessmentResult(row.studentId);
		}
		return result.ok
			? result.data
			: failedAssessmentResult(
					row.studentId,
					result.failure.detail ?? result.failure.code,
					publicationFailureKind(result.failure.status, result.failure.code)
				);
	}
}

function rethrowRequestControlFlow(error: unknown, ctx: FetchContext): void {
	if (isRedirect(error) || isHttpError(error) || ctx.signal.aborted) throw error;
}

export const gradingService = new GradingService(dependencies);

function requiredFeedbackLanguage(assessment: AssessmentDraft | StoredAssessment): string {
	if (!assessment.feedbackLanguage) throw new Error('Assessment has no feedback language');
	return assessment.feedbackLanguage;
}

function feedbackTooLarge(feedbackHtml: string): boolean {
	return feedbackHtml.length > MAX_PUBLISHED_FEEDBACK_CHARS;
}

function publicationFailureKind(status: number, code: string): AssessmentSendFailureKind {
	if (code === 'assessment_sending') return 'sending';
	if (code === 'stale_assessment') return 'stale-assessment';
	if (code === 'stale_rubric') return 'stale-rubric';
	if (code === 'stale_course') return 'stale-course';
	if (code === 'exercise_maximum_changed') return 'exercise-maximum-changed';
	if (code === 'stale_submission') return 'stale-submission';
	if (
		code === 'assessment_not_ready' ||
		code === 'assessment_incomplete' ||
		code === 'manual_submission_required'
	) {
		return 'not-ready';
	}
	return status >= 500 ? 'transport-uncertain' : 'definite';
}
