import * as v from 'valibot';
import { generatedIdSchema } from '$lib/utils/generated-id';
import { query, command, requested } from '$app/server';
import {
	BackendRequestError,
	staffFeedbackService
} from '$lib/feedback/server/staff-feedback-service.server';
import type { CourseStudent, CourseStudentPoints } from '$lib/course/model/student';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import {
	studentSearchLimitSchema,
	studentSearchQuerySchema,
	studentSearchTagsSchema
} from '$lib/course/student-search';

export type StudentSearchResult = {
	students: CourseStudent[];
	total: number;
};

export const searchStudents = query(
	v.object({
		courseId: positiveSafeIntegerSchema,
		q: studentSearchQuerySchema,
		tags: v.optional(studentSearchTagsSchema),
		limit: v.optional(studentSearchLimitSchema)
	}),
	async (input): Promise<StudentSearchResult> => await staffFeedbackService.search(input)
);

export const getStudentPoints = query(
	v.object({ courseId: positiveSafeIntegerSchema, studentId: positiveSafeIntegerSchema }),
	async (input): Promise<CourseStudentPoints> => await staffFeedbackService.points(input)
);

export const newestDocumentId = query(
	v.object({ courseId: positiveSafeIntegerSchema, studentId: positiveSafeIntegerSchema }),
	async (input): Promise<string | null> => await staffFeedbackService.newestDocumentId(input)
);

export const deleteStudentDocument = command(
	v.object({
		courseId: positiveSafeIntegerSchema,
		studentId: positiveSafeIntegerSchema,
		documentId: generatedIdSchema,
		updatedAtMillis: positiveSafeIntegerSchema
	}),
	async (input) => {
		try {
			await staffFeedbackService.deleteDocument(input);
			await requested(newestDocumentId, 4).refreshAll();
			return { status: 'deleted' as const };
		} catch (error) {
			if (
				error instanceof BackendRequestError &&
				(error.status === 412 ||
					(error.status === 409 &&
						(error.body.code === 'revision_conflict' || error.body.code === 'stale_course')))
			) {
				return { status: 'conflict' as const };
			}
			throw error;
		}
	}
);
