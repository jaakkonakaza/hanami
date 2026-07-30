import type { StaffDocumentPageInput } from '$lib/documents/document-page';
import { listDocuments } from '$lib/documents/documents.server';
import { requestContext } from '$lib/server/backend';

export const documentPageService = {
	load(input: StaffDocumentPageInput) {
		const { courseId, ...options } = input;
		return listDocuments(requestContext(), courseId, options);
	}
};
