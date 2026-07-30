import type { AssessmentDraft } from './assessment-schema';

export type SaveAssessmentInput = {
	courseId: number;
	exerciseId: number;
	studentId: number;
	assessment: AssessmentDraft;
	status: 'DRAFT' | 'READY';
	expectedRevision: string | null;
	acknowledgeRubricRevision: boolean;
};

export type AssessmentSaveConflict =
	| 'already-sent'
	| 'sending'
	| 'stale-assessment'
	| 'stale-rubric'
	| 'stale-course'
	| 'another-grader';

export type AssessmentSaveFailure = 'feedback-too-large';

export type SaveAssessmentResult =
	| {
			success: true;
			revision: string;
			/** The rubric revision the row was re-stamped with, claimed by the client's next save. */
			rubricRevision?: number;
	  }
	| {
			success: false;
			retryable: boolean;
			conflictReason: AssessmentSaveConflict | null;
			failureReason?: AssessmentSaveFailure | null;
	  };
