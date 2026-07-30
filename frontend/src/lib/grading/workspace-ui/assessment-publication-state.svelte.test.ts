import { describe, expect, it, vi } from 'vitest';
import type { AssessmentSendResult } from '$lib/grading/assessment-send-result';
import type { PublicationSettlement } from './assessment-state.svelte';
import { AssessmentPublicationState } from './assessment-publication-state.svelte';

const recorded = { studentId: 42, status: 'recorded' as const, points: 8 };

function setup(
	overrides: {
		prepare?: () => Promise<boolean>;
		publish?: () => Promise<AssessmentSendResult>;
	} = {}
) {
	const settlements: PublicationSettlement[] = [];
	const publish = vi.fn(overrides.publish ?? (async () => recorded));
	const state = new AssessmentPublicationState({
		prepare: overrides.prepare ?? (async () => true),
		publish,
		settle: (settlement) => settlements.push(settlement)
	});
	return { state, publish, settlements };
}

describe('AssessmentPublicationState', () => {
	it('stops before publication when preparation fails and releases the lock', async () => {
		const { state, publish, settlements } = setup({
			prepare: async () => false
		});

		await state.send();

		expect(state.error).toBe('save');
		expect(publish).not.toHaveBeenCalled();
		expect(settlements).toEqual(['cancelled']);
		expect(state.sending).toBe(false);
	});

	it('records confirmed publication', async () => {
		const { state, settlements } = setup();

		await state.send();

		expect(settlements).toEqual(['recorded']);
		expect(state.error).toBeNull();
		expect(state.warning).toBeNull();
	});

	it('settles an already-sent race as recorded without inventing points', async () => {
		const { state, settlements } = setup({
			publish: async () => ({ studentId: 42, status: 'already-recorded' })
		});

		await state.send();

		expect(settlements).toEqual(['recorded']);
		expect(state.error).toBeNull();
		expect(state.warning).toBeNull();
	});

	it('keeps ambiguous publication distinct from failure', async () => {
		const { state, settlements } = setup({
			publish: async () => ({
				studentId: 42,
				status: 'reconciliation-required',
				points: 8
			})
		});

		await state.send();

		expect(state.error).toBeNull();
		expect(state.warning).toBe('reconciliation');
		expect(settlements).toEqual(['reconciliation']);
	});

	it('treats a rejected publication request as uncertain delivery', async () => {
		const { state, settlements } = setup({
			publish: async () => {
				throw new Error('connection closed');
			}
		});

		await state.send();

		expect(state.error).toBeNull();
		expect(state.warning).toBe('delivery-uncertain');
		expect(settlements).toEqual(['delivery-uncertain']);
	});

	it.each(['sending', 'transport-uncertain'] as const)(
		'keeps a typed %s failure frozen for reconciliation',
		async (kind) => {
			const { state, settlements } = setup({
				publish: async () => ({
					studentId: 42,
					status: 'failed',
					kind,
					error: 'Outcome unknown'
				})
			});

			await state.send();

			expect(state.error).toBeNull();
			expect(state.warning).toBe('delivery-uncertain');
			expect(settlements).toEqual(['delivery-uncertain']);
		}
	);

	it('settles rejected publication and retry preparation independently', async () => {
		const prepare = vi.fn().mockResolvedValueOnce(true).mockResolvedValueOnce(false);
		const { state, settlements } = setup({
			prepare,
			publish: async () => ({
				studentId: 42,
				status: 'failed',
				kind: 'definite',
				error: 'rejected'
			})
		});

		await state.send();
		expect(state.error).toBe('send');
		expect(settlements).toEqual(['failed']);

		await state.retrySave();
		expect(state.error).toBe('save');
		expect(settlements).toEqual(['failed', 'cancelled']);
	});

	it('requires a reload and review for a stale publication contract', async () => {
		const { state, settlements } = setup({
			publish: async () => ({
				studentId: 42,
				status: 'failed',
				kind: 'stale-course',
				error: 'Course changed'
			})
		});

		await state.send();

		expect(state.error).toBe('review-required');
		expect(state.warning).toBeNull();
		expect(settlements).toEqual(['review-required']);
	});

	it('ignores duplicate send requests while publication is in flight', async () => {
		let finish: ((value: typeof recorded) => void) | undefined;
		const publish = () => new Promise<typeof recorded>((resolve) => (finish = resolve));
		const { state, settlements } = setup({ publish });

		const first = state.send();
		const second = state.send();
		await vi.waitFor(() => expect(state.sending).toBe(true));
		expect(finish).toBeTypeOf('function');

		finish?.(recorded);
		await Promise.all([first, second]);
		expect(settlements).toEqual(['recorded']);
	});
});
