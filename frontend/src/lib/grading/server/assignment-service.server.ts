import { requestContext } from '$lib/server/backend';
import { autoAssign, updateAssignments } from './grading-api.server';

export const assignmentService = {
	save(input: {
		courseId: number;
		exerciseId: number;
		changes: { studentId: number; assigneeUserId: number | null }[];
	}) {
		return updateAssignments(requestContext(), input.courseId, input.exerciseId, input.changes);
	},
	autoAssign(input: { courseId: number; exerciseId: number; replaceExisting: boolean }) {
		return autoAssign(requestContext(), input.courseId, input.exerciseId, input.replaceExisting);
	}
};
