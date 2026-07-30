import * as v from 'valibot';
import { query } from '$app/server';
import type { LoadedFile } from './review-files';
import { reviewFileService } from './server/review-file-service.server';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { SUBMISSION_CONTENT_LIMITS } from '$lib/submissions/submission-content-limits';

const filenameSchema = v.pipe(
	v.string(),
	v.nonEmpty(),
	v.maxLength(SUBMISSION_CONTENT_LIMITS.filenameChars)
);

export const getSubmissionFiles = query(
	v.object({
		courseId: positiveSafeIntegerSchema,
		weekId: positiveSafeIntegerSchema,
		module: v.string(),
		exerciseId: positiveSafeIntegerSchema,
		submissionId: positiveSafeIntegerSchema,
		filenames: v.pipe(
			v.array(filenameSchema),
			v.minLength(1),
			v.maxLength(SUBMISSION_CONTENT_LIMITS.files)
		)
	}),
	async (input): Promise<LoadedFile[]> => await reviewFileService.load(input)
);
