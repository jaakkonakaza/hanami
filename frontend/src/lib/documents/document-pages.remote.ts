import { query } from '$app/server';
import { staffDocumentPageInputSchema, type StaffDocumentPage } from '$lib/documents/document-page';
import { documentPageService } from './server/document-page-service.server';

export const loadDocumentPage = query(
	staffDocumentPageInputSchema,
	async (input): Promise<StaffDocumentPage> => await documentPageService.load(input)
);
