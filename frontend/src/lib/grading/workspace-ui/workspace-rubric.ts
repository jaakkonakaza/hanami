import type { Rubric } from '$lib/grading/rubric-model';
import type { InitialGradingStudent } from '$lib/grading/workspace';

export type WorkspaceRubric = { rubric: Rubric; revision: number | null };

/**
 * A sent assessment is graded, previewed, and translated against the rubric snapshot stored with
 * it, so it stays readable after the exercise rubric changes or disappears.
 */
function publishedRubric(student: InitialGradingStudent | null): WorkspaceRubric | null {
	const row = student?.status === 'ready' ? student.data.assessment : null;
	if (row?.status !== 'SENT') return null;
	const snapshot = row.assessment.rubricSnapshot;
	return snapshot ? { rubric: snapshot, revision: row.assessment.rubricRevision ?? null } : null;
}

export function workspaceRubricForStudent(
	student: InitialGradingStudent | null,
	current: WorkspaceRubric | null
): WorkspaceRubric | null {
	const row = student?.status === 'ready' ? student.data.assessment : null;
	return row?.status === 'SENT' ? publishedRubric(student) : current;
}
