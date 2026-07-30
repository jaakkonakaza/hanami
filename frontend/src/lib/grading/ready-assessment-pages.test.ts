import { describe, expect, it, vi } from 'vitest';
import type { AssessmentSendResult } from './assessment-send-result';
import { processReadyAssessmentPages } from './ready-assessment-pages';

describe('processReadyAssessmentPages', () => {
	it('consumes and discards each bounded page while retaining only aggregate counts', async () => {
		const first: AssessmentSendResult[] = [
			{ studentId: 1, status: 'recorded', points: 5 },
			{
				studentId: 2,
				status: 'failed',
				kind: 'transport-uncertain',
				error: 'unknown'
			}
		];
		const second: AssessmentSendResult[] = [
			{ studentId: 3, status: 'failed', kind: 'stale-assessment', error: 'changed' }
		];
		const loadPage = vi.fn(async (cursor: number | null) =>
			cursor === null
				? { results: first, nextCursor: 2, error: null }
				: { results: second, nextCursor: null, error: null }
		);
		const consumed: Array<readonly AssessmentSendResult[]> = [];

		const outcome = await processReadyAssessmentPages(loadPage, (results) => {
			consumed.push(results);
		});

		expect(loadPage.mock.calls).toEqual([[null], [2]]);
		expect(consumed).toEqual([first, second]);
		expect(outcome).toEqual({
			summary: { sent: 1, warning: 1, failed: 1 },
			error: null
		});
		expect(outcome).not.toHaveProperty('results');
	});

	it('keeps the processed-page summary when a later page reports an error', async () => {
		const consumePage = vi.fn();
		const outcome = await processReadyAssessmentPages(
			async (cursor) =>
				cursor === null
					? {
							results: [{ studentId: 1, status: 'recorded' as const, points: 5 }],
							nextCursor: 1,
							error: null
						}
					: {
							results: [],
							nextCursor: null,
							error: 'backend unavailable'
						},
			consumePage
		);

		expect(consumePage).toHaveBeenCalledTimes(2);
		expect(outcome).toEqual({
			summary: { sent: 1, warning: 0, failed: 0 },
			error: 'backend unavailable'
		});
	});
});
