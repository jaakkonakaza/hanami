import { BackendRequestError, requestContext } from '$lib/server/backend';
import { deleteDocument, listDocuments } from '$lib/documents/documents.server';
import { getCourseStudentPoints, searchCourseStudents } from '$lib/course/course.server';

export { BackendRequestError };

export const staffFeedbackService = {
	async search(input: { courseId: number; q: string; tags?: string[]; limit?: number }) {
		const activeTags = input.tags ?? [];
		const requestedLimit = input.limit ?? 20;
		return await searchCourseStudents(requestContext(), input.courseId, {
			q: input.q,
			limit: requestedLimit,
			...(activeTags.length ? { tags: activeTags } : {})
		});
	},
	points(input: { courseId: number; studentId: number }) {
		return getCourseStudentPoints(requestContext(), input.courseId, input.studentId);
	},
	async newestDocumentId(input: { courseId: number; studentId: number }) {
		const page = await listDocuments(requestContext(), input.courseId, {
			studentId: input.studentId,
			sort: 'modified',
			direction: 'desc',
			limit: 1
		});
		return page.items[0]?.id ?? null;
	},
	async deleteDocument(input: {
		courseId: number;
		studentId: number;
		documentId: string;
		updatedAtMillis: number;
	}) {
		await deleteDocument(
			requestContext(),
			input.courseId,
			String(input.studentId),
			input.documentId,
			input.updatedAtMillis
		);
	}
};
