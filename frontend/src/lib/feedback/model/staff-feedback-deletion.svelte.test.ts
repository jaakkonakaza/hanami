import { describe, expect, it, vi } from 'vitest';
import type { StaffFeedbackDocument } from './staff-feedbacks';
import { StaffFeedbackDeletionState } from './staff-feedback-deletion.svelte';

const document: StaffFeedbackDocument = {
	id: 'document',
	docId: 'document',
	title: 'Feedback',
	student: {
		id: 7,
		name: 'Ada',
		email: 'ada@example.test',
		tagSlugs: [],
		participantPageUrl: null
	},
	updatedAtMillis: 123,
	lastModifiedISO: '2026-07-21T00:00:00.000Z',
	comments: 1,
	sharedWithStudent: false
};

describe('StaffFeedbackDeletionState', () => {
	it('retains the confirmation target after a failed deletion', async () => {
		const remove = vi.fn(async () => {
			throw new Error('Unavailable');
		});
		const state = new StaffFeedbackDeletionState(42, remove);
		state.open(document);

		await expect(state.confirm()).resolves.toEqual({ ok: false, detail: 'Unavailable' });
		expect(state.target).toEqual(document);
		expect(state.deleting).toBe(false);
		expect(remove).toHaveBeenCalledWith({
			courseId: 42,
			studentId: 7,
			documentId: 'document',
			updatedAtMillis: 123
		});
	});

	it('freezes deletion after a revision conflict without removing the target optimistically', async () => {
		const remove = vi.fn(async () => ({ status: 'conflict' as const }));
		const state = new StaffFeedbackDeletionState(42, remove);
		state.open(document);

		await expect(state.confirm()).resolves.toEqual({ ok: false, conflict: true });
		expect(state.target).toBeNull();
		expect(state.conflicted).toBe(true);
		expect(remove).toHaveBeenCalledOnce();

		state.open(document);
		expect(state.target).toBeNull();
		expect(remove).toHaveBeenCalledOnce();
	});
});
