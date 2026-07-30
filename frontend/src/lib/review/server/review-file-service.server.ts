import { requestContext } from '$lib/server/backend';
import { getCourse } from '$lib/course/course.server';
import { loadSubmissionFiles } from './review-files.server';

export const reviewFileService = {
	async load(input: {
		courseId: number;
		weekId: number;
		module: string;
		exerciseId: number;
		submissionId: number;
		filenames: string[];
	}) {
		const ctx = requestContext();
		const { course, aplusUrl } = await getCourse(ctx, input.courseId);
		return await loadSubmissionFiles(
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
			input.filenames
		);
	}
};
