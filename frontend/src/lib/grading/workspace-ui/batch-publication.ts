import {
	assessmentNeedsReconciliation,
	assessmentRequiresReview,
	type AssessmentSendResult
} from '$lib/grading/assessment-send-result';
import type { AssessmentStatus, PublicationSettlement } from './assessment-state.svelte';

export type MountedBatchPreparation = 'publication' | 'flush' | 'none';

export function mountedBatchPreparation(
	status: AssessmentStatus | null,
	hasWorkspace: boolean
): MountedBatchPreparation {
	if (!hasWorkspace || status === 'SENT') return 'none';
	return status === 'READY' ? 'publication' : 'flush';
}

export function mountedBatchSettlement(
	studentId: number,
	results: readonly AssessmentSendResult[]
): PublicationSettlement {
	return mountedBatchPageSettlement(studentId, results) ?? 'delivery-uncertain';
}

export function mountedBatchPageSettlement(
	studentId: number,
	results: readonly AssessmentSendResult[]
): PublicationSettlement | null {
	const result = results.find((candidate) => candidate.studentId === studentId);
	if (!result) return null;
	if (result.status === 'recorded' || result.status === 'already-recorded') return 'recorded';
	if (result.status === 'reconciliation-required') return 'reconciliation';
	if (assessmentRequiresReview(result)) return 'review-required';
	return assessmentNeedsReconciliation(result) ? 'delivery-uncertain' : 'failed';
}
