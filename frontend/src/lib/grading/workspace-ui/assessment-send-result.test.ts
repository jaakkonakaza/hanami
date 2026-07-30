import { describe, expect, it } from 'vitest';
import {
	assessmentNeedsReconciliation,
	assessmentRequiresReview,
	assessmentWasPublished,
	assessmentWasRecorded,
	alreadyRecordedAssessmentResult,
	failedAssessmentResult,
	publishedAssessmentResult
} from '$lib/grading/assessment-send-result';

describe('assessment send result', () => {
	it('maps recorded publications to ordinary success', () => {
		const result = publishedAssessmentResult({ studentId: 12, points: 8, state: 'RECORDED' });

		expect(result).toEqual({ studentId: 12, status: 'recorded', points: 8 });
		expect(assessmentWasPublished(result)).toBe(true);
		expect(assessmentWasRecorded(result)).toBe(true);
	});

	it('treats an already-sent response as definitive without fabricating points', () => {
		const result = alreadyRecordedAssessmentResult(12);

		expect(result).toEqual({ studentId: 12, status: 'already-recorded' });
		expect(result).not.toHaveProperty('points');
		expect(assessmentWasPublished(result)).toBe(true);
		expect(assessmentWasRecorded(result)).toBe(true);
		expect(assessmentNeedsReconciliation(result)).toBe(false);
	});

	it('keeps reconciliation-required publications distinct from rejected sends', () => {
		const warning = publishedAssessmentResult({
			studentId: 12,
			points: 8,
			state: 'RECONCILIATION_REQUIRED'
		});
		const failure = failedAssessmentResult(13, 'Assessment changed');

		expect(warning).toEqual({
			studentId: 12,
			status: 'reconciliation-required',
			points: 8
		});
		expect(assessmentWasPublished(warning)).toBe(true);
		expect(assessmentWasRecorded(warning)).toBe(false);
		expect(assessmentWasPublished(failure)).toBe(false);
		expect(assessmentNeedsReconciliation(warning)).toBe(true);
		expect(assessmentNeedsReconciliation(failure)).toBe(false);
		expect(
			assessmentNeedsReconciliation(
				failedAssessmentResult(14, 'Publication is still in progress', 'sending')
			)
		).toBe(true);
	});

	it.each([
		'stale-assessment',
		'stale-rubric',
		'stale-course',
		'exercise-maximum-changed',
		'stale-submission',
		'not-ready'
	] as const)('marks %s as requiring a fresh review', (kind) => {
		expect(assessmentRequiresReview(failedAssessmentResult(12, 'Changed', kind))).toBe(true);
	});
});
