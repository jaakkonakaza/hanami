import * as v from 'valibot';
import { parseStudentProgress } from '$lib/course/model/progress';
import type { FetchContext } from '$lib/server/backend';
import { courseLang, getCourseWeeks } from '$lib/course/course.server';
import type { Course } from '$lib/course/model/course';
import { listDocuments } from '$lib/documents/documents.server';
import type { Document } from '$lib/documents/schema';
import {
	backendOperation,
	backendResponseError,
	createBackendClient,
	validateBackendData
} from '$lib/server/backend-client';
import { positivePathId } from '$lib/server/path-parameters';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { prepareStreamedRegion, settleStreamedRegion } from '$lib/navigation/streamed-region';
import {
	getCoursesCourseIdLangStudentsStudentIdBest,
	getCoursesCourseIdStudentsStudentId
} from '$lib/server/generated/backend-api';

/**
 * How long the server render waits for a region before streaming it instead. Every backend request
 * carries its own operation timeout, so the streamed branch is bounded without a second deadline.
 */
const SSR_PRELOAD_GRACE_MS = 300;
const studentProfileSchema = v.object({
	id: positiveSafeIntegerSchema,
	fullName: v.nullable(v.string()),
	username: v.nullable(v.string())
});

export async function findStudentName(
	ctx: FetchContext,
	courseId: number,
	studentId: string
): Promise<string | null> {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdStudentsStudentId({
			client: createBackendClient(ctx),
			path: { courseId, studentId: positivePathId(studentId) }
		})
	);
	if (response.status === 404) return null;
	if (!data) throw backendResponseError(error, response);
	const student = validateBackendData(response, () => v.parse(studentProfileSchema, data));
	return student.fullName ?? student.username ?? String(student.id);
}

export const emptyDocument = (studentId: string): Document => ({
	studentId,
	title: '',
	blocks: [],
	fileAnnotations: {}
});

export async function staffReviewData(
	ctx: FetchContext,
	course: Course,
	studentId: string,
	documentData: { document: Document; documentId: string | null; updatedAtMillis: number | null }
) {
	const lang = courseLang(course);
	const courseId = course.id;
	const numericStudentId = positivePathId(studentId);
	const grace = { kind: 'grace' as const, waitMs: SSR_PRELOAD_GRACE_MS };
	const region = <T>(promise: Promise<T>, name: string) =>
		prepareStreamedRegion(
			settleStreamedRegion(promise, { region: name, requestId: ctx.requestId }),
			grace
		);

	const studentProgress = async () => {
		const {
			data,
			error: backendError,
			response
		} = await backendOperation(
			getCoursesCourseIdLangStudentsStudentIdBest({
				client: createBackendClient(ctx),
				path: { courseId, lang, studentId: numericStudentId }
			})
		);
		if (!data) throw backendResponseError(backendError, response);
		return validateBackendData(response, () => parseStudentProgress(data));
	};

	const [weeksRegion, studentWeeksRegion, studentNameRegion, documentsRegion] = await Promise.all([
		region(getCourseWeeks(ctx, courseId, lang), 'review-outline'),
		region(studentProgress(), 'review-progress'),
		region(findStudentName(ctx, courseId, studentId), 'review-student'),
		region(
			listDocuments(ctx, courseId, {
				studentId: numericStudentId,
				sort: 'modified',
				direction: 'desc',
				limit: 50
			}),
			'review-documents'
		)
	]);

	return {
		course,
		lang,
		readOnly: false as const,
		weeksRegion,
		studentWeeksRegion,
		studentId,
		studentNameRegion,
		documentData,
		documentsRegion,
		hideCourseTabs: true
	};
}
