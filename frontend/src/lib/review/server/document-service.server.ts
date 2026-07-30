import { documentSchema, serializeDocument } from '$lib/documents/schema';
import { BackendRequestError, requestContext } from '$lib/server/backend';
import { createDocument, updateDocument } from '$lib/documents/documents.server';
import type { InferOutput } from 'valibot';

type Document = InferOutput<typeof documentSchema>;

export const reviewDocumentService = {
	async save(input: {
		courseId: number;
		studentId: string;
		documentId: string | null;
		expectedUpdatedAtMillis: number | null;
		document: Document;
	}) {
		const ctx = requestContext();
		const document = serializeDocument({ ...input.document, studentId: input.studentId });
		try {
			if (input.documentId === null) {
				const created = await createDocument(ctx, input.courseId, document);
				return {
					success: true as const,
					documentId: created.id,
					updatedAtMillis: created.updatedAtMillis
				};
			}
			if (input.expectedUpdatedAtMillis === null) {
				throw new Error('Updating document requires a revision');
			}
			const updatedAtMillis = await updateDocument(
				ctx,
				input.courseId,
				input.documentId,
				document,
				input.expectedUpdatedAtMillis
			);
			return updatedAtMillis === null
				? { success: false as const, conflict: true as const }
				: { success: true as const, documentId: input.documentId, updatedAtMillis };
		} catch (error) {
			if (
				error instanceof BackendRequestError &&
				(error.status === 412 ||
					(error.status === 409 &&
						(error.body.code === 'stale_course' || error.body.code === 'revision_conflict')))
			) {
				return { success: false as const, conflict: true as const };
			}
			throw error;
		}
	}
};
