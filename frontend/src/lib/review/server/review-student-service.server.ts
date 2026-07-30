import { listDocuments } from '$lib/documents/documents.server';
import { searchCourseStudents } from '$lib/course/course.server';
import { requestContext } from '$lib/server/backend';

export const reviewStudentService = {
	async search(input: { courseId: number; q: string; tags?: string[]; limit?: number }) {
		return await searchCourseStudents(requestContext(), input.courseId, {
			q: input.q,
			limit: input.limit ?? 20,
			...(input.tags?.length ? { tags: input.tags } : {})
		});
	},
	async newestDocumentId(input: { courseId: number; studentId: number }) {
		const page = await listDocuments(requestContext(), input.courseId, {
			studentId: input.studentId,
			sort: 'modified',
			direction: 'desc',
			limit: 1
		});
		return page.items[0]?.id ?? null;
	}
};
