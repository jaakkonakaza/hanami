import * as v from 'valibot';
import {
	staffDocumentPageSchema,
	type StaffDocumentPage,
	type StaffDocumentPageRequest
} from '$lib/documents/document-page';
import {
	documentDraft,
	storedDocumentFromStudent,
	storedDocumentSchema,
	studentStoredDocumentSchema,
	type StoredDocument
} from '$lib/documents/schema';
import type { FetchContext } from '$lib/server/backend';
import {
	backendOperation,
	backendResponseError,
	createBackendClient,
	validateBackendData
} from '$lib/server/backend-client';
import { positivePathId } from '$lib/server/path-parameters';
import { parseStrongRevisionEtag } from '$lib/http/revision';
import { generatedIdSchema } from '$lib/utils/generated-id';

import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import {
	deleteCoursesCourseIdStudentsStudentIdDocumentsDocumentId,
	getCoursesCourseIdDocuments,
	getCoursesCourseIdDocumentsDocumentId,
	getCoursesCourseIdMyDocumentsDocumentId,
	postCoursesCourseIdStudentsStudentIdDocuments,
	putCoursesCourseIdStudentsStudentIdDocumentsDocumentId
} from '$lib/server/generated/backend-api';

const sharedDocumentSchema = v.object({
	id: generatedIdSchema,
	updatedAtMillis: positiveSafeIntegerSchema,
	document: studentStoredDocumentSchema
});

const documentRecordSchema = v.object({
	id: generatedIdSchema,
	studentId: positiveSafeIntegerSchema,
	authorUserId: positiveSafeIntegerSchema,
	sharedWithStudent: v.boolean(),
	updatedAtMillis: positiveSafeIntegerSchema,
	document: storedDocumentSchema
});

const createdDocumentSchema = v.object({
	id: generatedIdSchema,
	updatedAtMillis: positiveSafeIntegerSchema
});

type SharedDocumentResponse = v.InferOutput<typeof sharedDocumentSchema>;
export type SharedDocument = {
	id: SharedDocumentResponse['id'];
	updatedAtMillis: SharedDocumentResponse['updatedAtMillis'];
	document: StoredDocument;
};
type DocumentRecord = v.InferOutput<typeof documentRecordSchema>;
type DocumentListOptions = Omit<StaffDocumentPageRequest, 'courseId'>;

export async function findDocument(
	ctx: FetchContext,
	courseId: number,
	documentId: string
): Promise<DocumentRecord | null> {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdDocumentsDocumentId({
			client: createBackendClient(ctx),
			path: { courseId, documentId }
		})
	);
	if (response.status === 404) return null;
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(documentRecordSchema, data));
}

export async function findMyDocument(
	ctx: FetchContext,
	courseId: number,
	documentId: string
): Promise<SharedDocument | null> {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdMyDocumentsDocumentId({
			client: createBackendClient(ctx),
			path: { courseId, documentId }
		})
	);
	if (response.status === 404) return null;
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => {
		const shared = v.parse(sharedDocumentSchema, data);
		const document: SharedDocument = {
			id: shared.id,
			updatedAtMillis: shared.updatedAtMillis,
			document: storedDocumentFromStudent(shared.document)
		};
		return document;
	});
}

export async function createDocument(
	ctx: FetchContext,
	courseId: number,
	doc: StoredDocument
): Promise<{ id: string; updatedAtMillis: number }> {
	const { data, error, response } = await backendOperation(
		postCoursesCourseIdStudentsStudentIdDocuments({
			client: createBackendClient(ctx),
			path: { courseId, studentId: positivePathId(doc.studentId) },
			body: documentDraft(doc)
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(createdDocumentSchema, data));
}

export async function updateDocument(
	ctx: FetchContext,
	courseId: number,
	documentId: string,
	doc: StoredDocument,
	expectedUpdatedAtMillis: number
): Promise<number | null> {
	const { error, response } = await backendOperation(
		putCoursesCourseIdStudentsStudentIdDocumentsDocumentId({
			client: createBackendClient(ctx),
			path: { courseId, studentId: positivePathId(doc.studentId), documentId },
			headers: { 'If-Match': `"${expectedUpdatedAtMillis}"` },
			body: documentDraft(doc)
		})
	);
	if (response.status === 409) return null;
	if (!response.ok) throw backendResponseError(error, response);
	return validateBackendData(response, () => {
		const updatedAtMillis = parseStrongRevisionEtag(response.headers.get('ETag'));
		if (updatedAtMillis === null) throw new TypeError('Document response has no strong revision');
		return updatedAtMillis;
	});
}

export async function deleteDocument(
	ctx: FetchContext,
	courseId: number,
	studentId: string,
	documentId: string,
	expectedUpdatedAtMillis: number
): Promise<void> {
	const { error, response } = await backendOperation(
		deleteCoursesCourseIdStudentsStudentIdDocumentsDocumentId({
			client: createBackendClient(ctx),
			path: { courseId, studentId: positivePathId(studentId), documentId },
			headers: { 'If-Match': `"${expectedUpdatedAtMillis}"` }
		})
	);
	if (!response.ok) throw backendResponseError(error, response);
}

export async function listDocuments(
	ctx: FetchContext,
	courseId: number,
	options: DocumentListOptions = {}
): Promise<StaffDocumentPage> {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdDocuments({
			client: createBackendClient(ctx),
			path: { courseId },
			query: {
				studentId: options.studentId,
				hasContent: options.hasContent,
				sort: options.sort,
				direction: options.direction,
				limit: options.limit,
				cursor: options.cursor
			}
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(staffDocumentPageSchema, data));
}
