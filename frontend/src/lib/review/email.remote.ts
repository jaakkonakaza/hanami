import * as v from 'valibot';
import { generatedIdSchema } from '$lib/utils/generated-id';
import { command } from '$app/server';
import { emailService } from '$lib/review/server/review-email-service.server';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';

const emailInput = v.object({
	courseId: positiveSafeIntegerSchema,
	documentId: generatedIdSchema,
	expectedUpdatedAtMillis: positiveSafeIntegerSchema
});

export const previewFeedbackEmail = command(emailInput, (input) => emailService.preview(input));

export const sendFeedbackEmail = command(emailInput, (input) => emailService.send(input));
