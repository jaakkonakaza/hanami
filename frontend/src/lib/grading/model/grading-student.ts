import type { AssessmentRow } from '../assessment-schema';
import type { SubmissionMeta } from './submission';

export type GradingStudentInput = {
	courseId: number;
	exerciseId: number;
	studentId: number;
	submissionId: number | null;
};

export type GradingStudentData = {
	assessment: AssessmentRow | null;
	submission: SubmissionMeta | null;
	lockedByOtherGrader: boolean;
};
