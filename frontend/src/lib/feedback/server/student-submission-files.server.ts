import { rebaseAplusUrl } from '$lib/aplus/url';
import { getCourse } from '$lib/course/course.server';
import type { AnnotatedFile } from '$lib/submissions/model/annotated-file';
import { fileKey } from '$lib/submissions/model/file-ref';
import {
	getStudentSubmissionContent,
	loadInlineFileContent
} from '$lib/submissions/submission-content.server';
import { requestContext } from '$lib/server/backend';

export const studentSubmissionFilesService = {
	async load(input: {
		courseId: number;
		submissionId: number;
		weekId?: number;
		module?: string;
	}): Promise<AnnotatedFile[]> {
		const ctx = requestContext();
		const { course, aplusUrl } = await getCourse(ctx, input.courseId);
		const bundle = await getStudentSubmissionContent(ctx, input.courseId, input.submissionId);
		return await Promise.all(
			bundle.files.map(
				async (file): Promise<AnnotatedFile> => ({
					fileId:
						input.weekId !== undefined && input.module !== undefined
							? fileKey({
									weekId: input.weekId,
									module: input.module,
									filename: file.filename,
									exerciseId: bundle.exerciseId,
									submissionId: input.submissionId
								})
							: file.filename,
					filename: file.filename,
					...(await loadInlineFileContent(
						{
							...file,
							aplusUrl: rebaseAplusUrl(aplusUrl, file.downloadUrl ?? bundle.htmlUrl)
						},
						course.highlightLanguages
					))
				})
			)
		);
	}
};
