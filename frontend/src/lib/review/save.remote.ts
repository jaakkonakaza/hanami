import { command } from '$app/server';
import { documentSchema } from '$lib/documents/schema';
import * as v from 'valibot';
import { generatedIdSchema } from '$lib/utils/generated-id';
import { reviewDocumentService } from './server/document-service.server';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';

export const saveStudentDocument = command(
	v.object({
		courseId: positiveSafeIntegerSchema,
		studentId: v.string(),
		documentId: v.nullable(generatedIdSchema),
		expectedUpdatedAtMillis: v.nullable(positiveSafeIntegerSchema),
		document: documentSchema
	}),
	(input) => reviewDocumentService.save(input)
);
