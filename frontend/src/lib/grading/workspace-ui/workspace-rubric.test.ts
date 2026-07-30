import { describe, expect, it } from 'vitest';
import type { StoredAssessment } from '$lib/grading/assessment-schema';
import type { Rubric } from '$lib/grading/rubric-model';
import type { InitialGradingStudent } from '$lib/grading/workspace';
import { workspaceRubricForStudent } from './workspace-rubric';

const current: Rubric = {
	title: 'Current rubric',
	type: 'points',
	aggregation: 'sum',
	categories: []
};
const snapshot: Exclude<StoredAssessment['rubricSnapshot'], null | undefined> = {
	title: 'Published rubric',
	type: 'points',
	aggregation: 'sum',
	outputMaxPoints: null,
	columns: [],
	categories: []
};

function student(
	status: 'DRAFT' | 'READY' | 'SENT',
	assessmentOverrides: Partial<StoredAssessment> = {}
): InitialGradingStudent {
	return {
		studentId: 7,
		submissionId: 10,
		status: 'ready',
		data: {
			assessment: {
				exerciseId: 8,
				studentId: 7,
				assessment: {
					rubricRevision: null,
					rubricStructureHash: null,
					rubricSnapshot: null,
					submissionId: 10,
					memberIds: [7],
					feedbackLanguage: 'en',
					selections: {},
					fileAnnotations: {},
					sourceExcerpts: {},
					generalFeedback: '',
					staffNotes: '',
					finalGrade: null,
					...assessmentOverrides
				},
				status,
				graderUserId: 3,
				sentAtMillis: status === 'SENT' ? 100 : null,
				sentByUserId: status === 'SENT' ? 3 : null,
				revision: '00000000-0000-4000-8000-000000000001'
			},
			submission: null,
			lockedByOtherGrader: false
		},
		initialFiles: []
	};
}

describe('workspace rubric ownership', () => {
	it('never lets a draft inherit its stored history snapshot', () => {
		expect(
			workspaceRubricForStudent(student('DRAFT', { rubricRevision: 3, rubricSnapshot: snapshot }), {
				rubric: current,
				revision: 7
			})
		).toEqual({ rubric: current, revision: 7 });
	});

	it('uses only the immutable snapshot for a sent assessment', () => {
		expect(
			workspaceRubricForStudent(student('SENT', { rubricRevision: 3, rubricSnapshot: snapshot }), {
				rubric: current,
				revision: 7
			})
		).toEqual({ rubric: snapshot, revision: 3 });
	});

	it('does not fall back to the current rubric when sent history is malformed', () => {
		expect(
			workspaceRubricForStudent(student('SENT'), {
				rubric: current,
				revision: 7
			})
		).toBeNull();
	});
});
