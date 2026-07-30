import {
	assessmentNeedsReconciliation,
	assessmentWasRecorded,
	type AssessmentSendResult
} from './assessment-send-result';

export type AssessmentBatchSummary = {
	sent: number;
	warning: number;
	failed: number;
};

export type ReadyAssessmentSendPage = {
	results: AssessmentSendResult[];
	nextCursor: number | null;
	error: string | null;
};

export type ReadyAssessmentPageOutcome = {
	summary: AssessmentBatchSummary;
	error: string | null;
};

export async function processReadyAssessmentPages(
	loadPage: (afterStudentId: number | null) => Promise<ReadyAssessmentSendPage>,
	consumePage: (results: readonly AssessmentSendResult[]) => void | Promise<void>
): Promise<ReadyAssessmentPageOutcome> {
	let afterStudentId: number | null = null;
	let summary: AssessmentBatchSummary = { sent: 0, warning: 0, failed: 0 };

	do {
		const page = await loadPage(afterStudentId);
		await consumePage(page.results);
		summary = addAssessmentResults(summary, page.results);
		if (page.error !== null) return { summary, error: page.error };
		if (page.nextCursor !== null && afterStudentId !== null && page.nextCursor <= afterStudentId) {
			return { summary, error: 'Invalid ready-assessment pagination cursor' };
		}
		afterStudentId = page.nextCursor;
	} while (afterStudentId !== null);

	return { summary, error: null };
}

function addAssessmentResults(
	summary: AssessmentBatchSummary,
	results: readonly AssessmentSendResult[]
): AssessmentBatchSummary {
	let sent = summary.sent;
	let warning = summary.warning;
	let failed = summary.failed;
	for (const result of results) {
		if (assessmentWasRecorded(result)) sent += 1;
		else if (assessmentNeedsReconciliation(result)) warning += 1;
		else failed += 1;
	}
	return { sent, warning, failed };
}
