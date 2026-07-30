import type { CourseStudent, CourseStudentPoints } from '$lib/course/model/student';
import type { StaffDocumentPageLoader } from '$lib/documents/document-page';

type StaffFeedbackSearchInput = {
	courseId: number;
	q: string;
	tags: string[];
	limit?: number;
};

type StaffFeedbackSearchResult = {
	students: CourseStudent[];
	total: number;
};

export type StaffFeedbackServices = {
	searchStudents: (input: StaffFeedbackSearchInput) => Promise<StaffFeedbackSearchResult>;
	loadStudentPoints: (input: {
		courseId: number;
		studentId: number;
	}) => Promise<CourseStudentPoints>;
	loadDocuments: StaffDocumentPageLoader;
	deleteDocument: (input: {
		courseId: number;
		studentId: number;
		documentId: string;
		updatedAtMillis: number;
	}) => Promise<{ status: 'deleted' | 'conflict' }>;
	saveFilterTags: (tags: string[]) => Promise<void>;
};
