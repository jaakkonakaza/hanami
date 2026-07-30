import * as v from 'valibot';
import { query } from '$app/server';
import { studentSubmissionFilesService } from './server/student-submission-files.server';
import type { AnnotatedFile } from '$lib/submissions/model/annotated-file';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';

export const loadMySubmissionFiles = query(
	v.object({
		courseId: positiveSafeIntegerSchema,
		submissionId: positiveSafeIntegerSchema,
		weekId: v.optional(positiveSafeIntegerSchema),
		module: v.optional(v.string())
	}),
	async (input): Promise<AnnotatedFile[]> => await studentSubmissionFilesService.load(input)
);
