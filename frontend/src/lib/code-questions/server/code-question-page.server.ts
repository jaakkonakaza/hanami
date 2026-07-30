import { error } from '@sveltejs/kit';
import type { CodeQuestionDetail, LoadedCodeQuestionFile } from '$lib/code-questions/model';
import type { FetchContext } from '$lib/server/backend';
import { WorkCapacityError } from '$lib/server/work-limiter';
import { codeQuestionService } from './code-question-service.server';

export function requireCodeQuestionDetail(detail: CodeQuestionDetail | null): CodeQuestionDetail {
	if (!detail) error(404, 'Question not found');
	return detail;
}

export async function codeQuestionPageData(
	context: FetchContext,
	courseId: number,
	requestId: string
) {
	const detail = requireCodeQuestionDetail(
		await codeQuestionService.detail(context, courseId, requestId)
	);
	const firstFile = detail.files[0];
	const initialFile: Promise<LoadedCodeQuestionFile | null> = firstFile
		? codeQuestionService
				.file({ courseId, requestId, fileId: firstFile.id }, context)
				.catch((error) => {
					if (error instanceof WorkCapacityError) return null;
					throw error;
				})
		: Promise.resolve(null);
	void initialFile.catch(() => {});
	return {
		detail,
		initialFile
	};
}
