import { query } from '$app/server';
import * as v from 'valibot';
import type { CourseStudent } from '$lib/course/model/student';
import { reviewStudentService } from '$lib/review/server/review-student-service.server';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import {
	studentSearchLimitSchema,
	studentSearchQuerySchema,
	studentSearchTagsSchema
} from '$lib/course/student-search';

export type ReviewStudentSearchResult = {
	students: CourseStudent[];
	total: number;
};

export const searchReviewStudents = query(
	v.object({
		courseId: positiveSafeIntegerSchema,
		q: studentSearchQuerySchema,
		tags: v.optional(studentSearchTagsSchema),
		limit: v.optional(studentSearchLimitSchema)
	}),
	async (input): Promise<ReviewStudentSearchResult> => await reviewStudentService.search(input)
);

export const newestReviewDocumentId = query(
	v.object({ courseId: positiveSafeIntegerSchema, studentId: positiveSafeIntegerSchema }),
	async (input): Promise<string | null> => await reviewStudentService.newestDocumentId(input)
);
