import * as v from 'valibot';
import { BackendRequestError, requestContext, type FetchContext } from '$lib/server/backend';
import {
	backendOperation,
	backendResponseError,
	createBackendClient,
	validateBackendData
} from '$lib/server/backend-client';
import { highlightToLines, langForFilename } from '$lib/server/highlighter';
import { cachedHighlight } from '$lib/server/highlight-cache.server';
import { lineDataWeight } from '$lib/server/highlight-weight';
import { createHash } from 'node:crypto';
import {
	codeQuestionDetailSchema,
	codeQuestionFilesChangedSchema,
	codeQuestionIdSchema,
	codeQuestionListSchema,
	createdCodeQuestionSchema,
	updateCodeQuestionSchema
} from '../schema';
import type {
	CodeQuestion,
	CodeQuestionDetail,
	CodeQuestionFilesChanged,
	CodeQuestionList,
	LoadedCodeQuestionFile
} from '../model';
import type { CodeQuestionSortDirection, CodeQuestionSortKey } from '../code-question-sort';
import { CODE_QUESTION_LIST_PAGE_LIMIT, type CodeQuestionRetentionDays } from '../constants';
import { parseStrongRevisionEtag } from '$lib/http/revision';
import {
	deleteCoursesCourseIdCodeQuestionsRequestId,
	deleteCoursesCourseIdCodeQuestionsRequestIdFilesFileId,
	getCoursesCourseIdCodeQuestions,
	getCoursesCourseIdCodeQuestionsMine,
	getCoursesCourseIdCodeQuestionsRequestId,
	getCoursesCourseIdCodeQuestionsRequestIdFilesFileId,
	postCoursesCourseIdCodeQuestions,
	postCoursesCourseIdCodeQuestionsRequestIdFiles,
	putCoursesCourseIdCodeQuestionsRequestId
} from '$lib/server/generated/backend-api';

export { BackendRequestError };

export async function materializeCodeQuestionFiles(files: File[]): Promise<File[]> {
	return Promise.all(
		files.map(async (file) => {
			if (file instanceof File) return file;
			const upload = file as {
				name: string;
				type: string;
				arrayBuffer: () => Promise<ArrayBuffer>;
			};
			return new File([await upload.arrayBuffer()], upload.name, { type: upload.type });
		})
	);
}

export const codeQuestionService = {
	async create(input: {
		courseId: number;
		title: string;
		retentionDays: CodeQuestionRetentionDays;
		files: File[];
	}): Promise<{ id: string; updatedAtMillis: number }> {
		const { data, error, response } = await backendOperation(
			postCoursesCourseIdCodeQuestions({
				client: createBackendClient(requestContext()),
				path: { courseId: input.courseId },
				body: {
					title: input.title,
					retentionDays: input.retentionDays,
					files: await materializeCodeQuestionFiles(input.files)
				}
			})
		);
		if (!data) throw backendResponseError(error, response);
		return validateBackendData(response, () => v.parse(createdCodeQuestionSchema, data));
	},

	async addFiles(input: {
		courseId: number;
		requestId: string;
		expectedUpdatedAtMillis: number;
		files: File[];
	}): Promise<CodeQuestionFilesChanged> {
		const { data, error, response } = await backendOperation(
			postCoursesCourseIdCodeQuestionsRequestIdFiles({
				client: createBackendClient(requestContext()),
				path: { courseId: input.courseId, requestId: input.requestId },
				headers: { 'If-Match': `"${input.expectedUpdatedAtMillis}"` },
				body: { files: await materializeCodeQuestionFiles(input.files) }
			})
		);
		if (!data) throw backendResponseError(error, response);
		return validateBackendData(response, () => v.parse(codeQuestionFilesChangedSchema, data));
	},

	async deleteFile(input: {
		courseId: number;
		requestId: string;
		fileId: string;
		expectedUpdatedAtMillis: number;
	}): Promise<CodeQuestionFilesChanged> {
		const { error, data, response } = await backendOperation(
			deleteCoursesCourseIdCodeQuestionsRequestIdFilesFileId({
				client: createBackendClient(requestContext()),
				path: {
					courseId: input.courseId,
					requestId: input.requestId,
					fileId: input.fileId
				},
				headers: { 'If-Match': `"${input.expectedUpdatedAtMillis}"` }
			})
		);
		if (!data) throw backendResponseError(error, response);
		return validateBackendData(response, () => v.parse(codeQuestionFilesChangedSchema, data));
	},

	async list(ctx: FetchContext, courseId: number, staff: boolean): Promise<CodeQuestionList> {
		const client = createBackendClient(ctx);
		const { data, error, response } = staff
			? await backendOperation(
					getCoursesCourseIdCodeQuestions({
						client,
						path: { courseId },
						query: {
							limit: CODE_QUESTION_LIST_PAGE_LIMIT,
							sort: 'expires',
							direction: 'asc'
						}
					})
				)
			: await backendOperation(
					getCoursesCourseIdCodeQuestionsMine({
						client,
						path: { courseId }
					})
				);
		if (!data) throw backendResponseError(error, response);
		return validateBackendData(response, () => v.parse(codeQuestionListSchema, data));
	},

	async listPage(input: {
		courseId: number;
		cursor?: string;
		search?: string;
		sort: CodeQuestionSortKey;
		direction: CodeQuestionSortDirection;
	}): Promise<CodeQuestionList> {
		const { data, error, response } = await backendOperation(
			getCoursesCourseIdCodeQuestions({
				client: createBackendClient(requestContext()),
				path: { courseId: input.courseId },
				query: {
					limit: CODE_QUESTION_LIST_PAGE_LIMIT,
					cursor: input.cursor,
					search: input.search,
					sort: input.sort,
					direction: input.direction
				}
			})
		);
		if (!data) throw backendResponseError(error, response);
		return validateBackendData(response, () => v.parse(codeQuestionListSchema, data));
	},

	async detail(
		ctx: FetchContext,
		courseId: number,
		requestId: string
	): Promise<CodeQuestionDetail | null> {
		const { data, error, response } = await backendOperation(
			getCoursesCourseIdCodeQuestionsRequestId({
				client: createBackendClient(ctx),
				path: { courseId, requestId }
			})
		);
		if (response.status === 404) return null;
		if (!data) throw backendResponseError(error, response);
		return validateBackendData(response, () => v.parse(codeQuestionDetailSchema, data));
	},

	async file(
		input: {
			courseId: number;
			requestId: string;
			fileId: string;
		},
		ctx: FetchContext = requestContext()
	): Promise<LoadedCodeQuestionFile> {
		const { data, error, response } = await backendOperation(
			getCoursesCourseIdCodeQuestionsRequestIdFilesFileId({
				client: createBackendClient(ctx),
				path: {
					courseId: input.courseId,
					requestId: input.requestId,
					fileId: input.fileId
				}
			})
		);
		if (!data) throw backendResponseError(error, response);
		const file = validateBackendData(response, () =>
			v.parse(
				v.object({
					id: codeQuestionIdSchema,
					path: v.string(),
					content: v.string(),
					highlightLanguages: v.array(v.string())
				}),
				data
			)
		);
		const lang = await langForFilename(file.path, file.highlightLanguages);
		const key = createHash('sha256')
			.update(file.path)
			.update('\0')
			.update(lang)
			.update('\0')
			.update(file.content)
			.digest('base64url');
		const lines = await cachedHighlight(
			'code-question',
			key,
			Buffer.byteLength(file.content),
			() => highlightToLines({ code: file.content, lang }),
			lineDataWeight
		);
		return { id: file.id, path: file.path, lines };
	},

	async update(input: {
		courseId: number;
		requestId: string;
		expectedUpdatedAtMillis: number;
		title: string;
		retentionDays: CodeQuestionRetentionDays;
		questions: CodeQuestion[];
	}): Promise<{ updatedAtMillis: number }> {
		v.parse(updateCodeQuestionSchema, input);
		const { error, response } = await backendOperation(
			putCoursesCourseIdCodeQuestionsRequestId({
				client: createBackendClient(requestContext()),
				path: { courseId: input.courseId, requestId: input.requestId },
				headers: { 'If-Match': `"${input.expectedUpdatedAtMillis}"` },
				body: {
					title: input.title,
					retentionDays: input.retentionDays,
					questions: input.questions
				}
			})
		);
		if (!response.ok) throw backendResponseError(error, response);
		return validateBackendData(response, () => {
			const updatedAtMillis = parseStrongRevisionEtag(response.headers.get('etag'));
			if (updatedAtMillis === null) throw new TypeError('Missing code question revision');
			return { updatedAtMillis };
		});
	},

	async delete(
		courseId: number,
		requestId: string,
		expectedUpdatedAtMillis: number
	): Promise<void> {
		const { error, response } = await backendOperation(
			deleteCoursesCourseIdCodeQuestionsRequestId({
				client: createBackendClient(requestContext()),
				path: { courseId, requestId },
				headers: { 'If-Match': `"${expectedUpdatedAtMillis}"` }
			})
		);
		if (!response.ok) throw backendResponseError(error, response);
	}
};
