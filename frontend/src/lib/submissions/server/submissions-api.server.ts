import * as v from 'valibot';
import {
	submissionContentBundleSchema,
	type SubmissionContentBundle
} from './submission-file-content.server';
import { BackendRequestError, type FetchContext } from '$lib/server/backend';
import {
	backendErrorBody,
	backendOperation,
	backendResponseError,
	createBackendClient,
	createBackendStreamingClient,
	validateBackendData
} from '$lib/server/backend-client';
import { safeRequestId } from '$lib/http/request-id';
import {
	getCoursesCourseIdGradingExerciseIdSubmissionsSubmissionIdArchive,
	getCoursesCourseIdGradingExerciseIdSubmissionsSubmissionIdContent,
	getCoursesCourseIdMySubmissionsSubmissionId
} from '$lib/server/generated/backend-api';

export type SubmissionArchiveStream = {
	body: ReadableStream<Uint8Array>;
	contentType: 'application/zip';
	contentDisposition: string;
	contentLength: number | null;
};

export async function getStaffSubmissionContent(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number,
	submissionId: number,
	signal?: AbortSignal
): Promise<SubmissionContentBundle> {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdGradingExerciseIdSubmissionsSubmissionIdContent({
			client: createBackendClient(ctx),
			path: { courseId, exerciseId, submissionId },
			signal
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(submissionContentBundleSchema, data));
}

export async function getStudentSubmissionContent(
	ctx: FetchContext,
	courseId: number,
	submissionId: number
): Promise<SubmissionContentBundle> {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdMySubmissionsSubmissionId({
			client: createBackendClient(ctx),
			path: { courseId, submissionId }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(submissionContentBundleSchema, data));
}

export async function streamSubmissionArchive(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number,
	submissionId: number
): Promise<SubmissionArchiveStream> {
	const { error, response } = await backendOperation(
		getCoursesCourseIdGradingExerciseIdSubmissionsSubmissionIdArchive({
			client: createBackendStreamingClient(ctx),
			path: { courseId, exerciseId, submissionId },
			headers: { Accept: 'application/zip' },
			parseAs: 'stream'
		})
	);
	if (!response.ok || !response.body) {
		throw new BackendRequestError(
			response.status,
			backendErrorBody(error, response.status, response.headers.get('x-request-id') ?? undefined)
		);
	}
	return validateSubmissionArchiveResponse(response.body, response);
}

export async function validateSubmissionArchiveResponse(
	body: ReadableStream<Uint8Array>,
	response: Response
): Promise<SubmissionArchiveStream> {
	const headers = response.headers;
	const contentType = headers.get('content-type')?.split(';', 1)[0].trim().toLowerCase();
	const disposition = headers.get('content-disposition') ?? '';
	const contentLength = headers.get('content-length');
	const validLength =
		contentLength === null ||
		(Number.isSafeInteger(Number(contentLength)) && Number(contentLength) >= 0);
	if (
		contentType !== 'application/zip' ||
		!/^attachment(?:;|$)/i.test(disposition) ||
		!/filename\*?=/i.test(disposition) ||
		!validLength
	) {
		await body.cancel().catch(() => undefined);
		throw new BackendRequestError(502, {
			code: 'invalid_backend_response',
			requestId: safeRequestId(headers.get('x-request-id'))
		});
	}
	return {
		body,
		contentType: 'application/zip',
		contentDisposition: disposition,
		contentLength: contentLength === null ? null : Number(contentLength)
	};
}
