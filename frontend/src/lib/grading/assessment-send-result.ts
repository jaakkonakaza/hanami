import * as v from 'valibot';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';

export type AssessmentSendFailureKind =
	| 'definite'
	| 'stale-assessment'
	| 'stale-rubric'
	| 'stale-course'
	| 'exercise-maximum-changed'
	| 'stale-submission'
	| 'not-ready'
	| 'sending'
	| 'transport-uncertain';

export type AssessmentSendResult =
	| { studentId: number; status: 'recorded'; points: number }
	| { studentId: number; status: 'already-recorded' }
	| { studentId: number; status: 'reconciliation-required'; points: number }
	| {
			studentId: number;
			status: 'failed';
			kind: AssessmentSendFailureKind;
			error: string;
	  };

const publicationResponseSchema = v.object({
	studentId: positiveSafeIntegerSchema,
	points: v.number(),
	state: v.picklist(['RECORDED', 'RECONCILIATION_REQUIRED'])
});

export function publishedAssessmentResult(value: unknown): AssessmentSendResult {
	const response = v.parse(publicationResponseSchema, value);
	return {
		studentId: response.studentId,
		status: response.state === 'RECORDED' ? 'recorded' : 'reconciliation-required',
		points: response.points
	};
}

export function failedAssessmentResult(
	studentId: number,
	error: string,
	kind: AssessmentSendFailureKind = 'definite'
): AssessmentSendResult {
	return { studentId, status: 'failed', kind, error };
}

export function alreadyRecordedAssessmentResult(studentId: number): AssessmentSendResult {
	return { studentId, status: 'already-recorded' };
}

export function assessmentWasPublished(
	result: AssessmentSendResult
): result is Exclude<AssessmentSendResult, { status: 'failed' }> {
	return result.status !== 'failed';
}

export function assessmentWasRecorded(
	result: AssessmentSendResult
): result is Extract<AssessmentSendResult, { status: 'recorded' | 'already-recorded' }> {
	return result.status === 'recorded' || result.status === 'already-recorded';
}

export function assessmentNeedsReconciliation(result: AssessmentSendResult): boolean {
	return (
		result.status === 'reconciliation-required' ||
		(result.status === 'failed' &&
			(result.kind === 'sending' || result.kind === 'transport-uncertain'))
	);
}

export function assessmentRequiresReview(result: AssessmentSendResult): boolean {
	return (
		result.status === 'failed' &&
		result.kind !== 'definite' &&
		result.kind !== 'sending' &&
		result.kind !== 'transport-uncertain'
	);
}
