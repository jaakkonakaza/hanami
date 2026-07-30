import { describe, expect, it, vi } from 'vitest';
import type { StaffFeedbackStudent } from './staff-feedbacks';
import { StaffFeedbackSelectionState } from './staff-feedback-selection.svelte';

const student: StaffFeedbackStudent = {
	id: 7,
	name: 'Ada',
	email: 'ada@example.test',
	tagSlugs: [],
	participantPageUrl: null
};

describe('StaffFeedbackSelectionState', () => {
	it('retains a searched student while updating URL-backed selection', () => {
		const updateHistory = vi.fn();
		const state = new StaffFeedbackSelectionState(null, updateHistory);

		state.showDocuments(student);
		expect(state.selected(new Map())).toEqual(student);
		expect(state.mobilePane).toBe('documents');
		expect(updateHistory).toHaveBeenLastCalledWith(7);

		state.toggle(student);
		expect(state.selectedStudentId).toBeNull();
		expect(state.mobilePane).toBe('students');
		expect(updateHistory).toHaveBeenLastCalledWith(null);
	});

	it('synchronizes the mobile pane with browser history selection', () => {
		const state = new StaffFeedbackSelectionState(7, vi.fn());

		state.synchronize(null);
		expect(state.mobilePane).toBe('students');

		state.synchronize(7);
		expect(state.mobilePane).toBe('documents');
	});
});
