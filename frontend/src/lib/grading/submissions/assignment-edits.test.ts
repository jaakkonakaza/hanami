import { describe, expect, it } from 'vitest';
import {
	assigneeValues,
	beginAssignmentChange,
	createAssignmentEditState,
	rollbackAssignmentChange,
	switchAssignmentExercise
} from './assignment-edits';

const entries = [{ studentId: 5, assigneeUserId: 10 }];

describe('assignment edits', () => {
	it('drops optimistic values when the selected exercise changes', () => {
		const edited = beginAssignmentChange(createAssignmentEditState(100), entries, 100, 5, 11).state;
		const nextExercise = switchAssignmentExercise(edited, 200);

		expect(assigneeValues([{ studentId: 5, assigneeUserId: 20 }], nextExercise, 200)).toEqual({
			5: 20
		});
	});

	it('does not let an older failure roll back a newer change', () => {
		const first = beginAssignmentChange(createAssignmentEditState(100), entries, 100, 5, 11);
		const second = beginAssignmentChange(first.state, entries, 100, 5, 12);
		const afterOldFailure = rollbackAssignmentChange(second.state, first.change);

		expect(assigneeValues(entries, afterOldFailure, 100)[5]).toBe(12);
		expect(
			assigneeValues(entries, rollbackAssignmentChange(afterOldFailure, second.change), 100)[5]
		).toBe(11);
	});
});
