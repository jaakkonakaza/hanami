import type { FetchContext } from '$lib/server/backend';
import { loadSubmission } from '$lib/review/review-files.server';
import type { Course } from '$lib/course/model/course';
import type { LoadedFile } from '$lib/review/review-files';
import { getAssessmentAccess } from './grading-api.server';
import type { SubmissionMeta } from '$lib/grading/model/submission';
import type { GradingStudentData, GradingStudentInput } from '../model/grading-student';

type SubmissionDetail = {
	grade: number;
	status: string;
	htmlUrl: string;
	feedbackHtml: string;
	maxPoints: number;
	submitterIds: number[];
};

export function submissionMeta(
	detail: SubmissionDetail,
	submissionTags: string[],
	fileCount: number
): SubmissionMeta {
	return {
		grade: detail.grade,
		maxPoints: detail.maxPoints,
		status: detail.status,
		htmlUrl: detail.htmlUrl,
		fileCount,
		autoFeedback: detail.feedbackHtml,
		submitters: detail.submitterIds,
		submissionTags
	};
}

export async function loadGradingAssessment(
	ctx: FetchContext,
	{ courseId, exerciseId, studentId }: Omit<GradingStudentInput, 'submissionId'>
): Promise<Omit<GradingStudentData, 'submission'>> {
	return await getAssessmentAccess(ctx, courseId, exerciseId, studentId);
}

export async function loadGradingStudent(
	ctx: FetchContext,
	course: Course,
	aplusUrl: string,
	input: GradingStudentInput & { weekId: number; module: string; filename: string }
): Promise<GradingStudentData & { initialFiles: LoadedFile[] }> {
	if (input.submissionId === null) {
		return { ...(await loadGradingAssessment(ctx, input)), submission: null, initialFiles: [] };
	}
	const [assessment, loaded] = await Promise.all([
		loadGradingAssessment(ctx, input),
		loadSubmission(
			ctx,
			course,
			aplusUrl,
			{
				weekId: input.weekId,
				module: input.module,
				exerciseId: input.exerciseId,
				submissionId: input.submissionId
			},
			undefined,
			[input.filename]
		)
	]);
	return {
		...assessment,
		submission: submissionMeta(loaded.submission, loaded.submissionTags, loaded.fileCount),
		initialFiles: loaded.files
	};
}
