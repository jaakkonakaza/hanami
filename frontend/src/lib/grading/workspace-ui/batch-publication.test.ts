import { describe, expect, it } from 'vitest';
import {
	mountedBatchPageSettlement,
	mountedBatchPreparation,
	mountedBatchSettlement
} from './batch-publication';

describe('mounted batch publication', () => {
	it('prepares only a mounted READY row for publication', () => {
		expect(mountedBatchPreparation('READY', true)).toBe('publication');
		expect(mountedBatchPreparation('DRAFT', true)).toBe('flush');
		expect(mountedBatchPreparation(null, true)).toBe('flush');
		expect(mountedBatchPreparation('SENT', true)).toBe('none');
		expect(mountedBatchPreparation('READY', false)).toBe('none');
	});

	it('keeps missing and typed uncertain outcomes frozen for reconciliation', () => {
		expect(mountedBatchSettlement(7, [])).toBe('delivery-uncertain');
		expect(
			mountedBatchSettlement(7, [
				{
					studentId: 7,
					status: 'failed',
					kind: 'sending',
					error: 'Still sending'
				}
			])
		).toBe('delivery-uncertain');
		expect(
			mountedBatchSettlement(7, [
				{
					studentId: 7,
					status: 'failed',
					kind: 'stale-assessment',
					error: 'Assessment changed'
				}
			])
		).toBe('review-required');
	});

	it('waits across bounded pages before treating a mounted result as missing', () => {
		expect(
			mountedBatchPageSettlement(7, [{ studentId: 6, status: 'recorded', points: 5 }])
		).toBeNull();
		expect(mountedBatchPageSettlement(7, [{ studentId: 7, status: 'recorded', points: 4 }])).toBe(
			'recorded'
		);
		expect(mountedBatchSettlement(7, [])).toBe('delivery-uncertain');
	});

	it('settles an already-sent batch race as recorded', () => {
		expect(mountedBatchSettlement(7, [{ studentId: 7, status: 'already-recorded' }])).toBe(
			'recorded'
		);
	});
});
