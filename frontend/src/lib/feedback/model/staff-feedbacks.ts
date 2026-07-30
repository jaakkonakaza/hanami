import type { CourseStudentList, CourseStudentPoints } from '$lib/course/model/student';
import type { CourseStudentDisplay } from '$lib/course/model/student-schema';
import { EMPTY_COURSE_STUDENT_LIST } from '$lib/course/model/student';
import type { StaffDocumentSummary } from '$lib/documents/document-page';

export type StaffFeedbackData = CourseStudentList & {
	documents: StaffFeedbackDocumentSource[];
	documentNextCursor: string | null;
	aplusUrl: string | null;
};

export type StaffFeedbackCourse = {
	id: number;
	slug: string;
	name: string;
};

export type StaffFeedbackDocumentSource = StaffDocumentSummary;

export type StaffFeedbackStudent = {
	id: number;
	name: string;
	email: string;
	tagSlugs: string[];
	participantPageUrl: string | null;
};

export type StaffFeedbackDocument = {
	id: string;
	docId: string;
	title: string;
	student: StaffFeedbackStudent;
	updatedAtMillis: number;
	lastModifiedISO: string;
	comments: number;
	sharedWithStudent: boolean;
};

export type StudentPointsState = {
	data?: CourseStudentPoints;
	isPending: boolean;
	isError: boolean;
};

export type StaffFeedbackSortKey = 'title' | 'modified' | 'comments';
export type StaffFeedbackMobilePane = 'students' | 'documents';

export const EMPTY_STAFF_FEEDBACK_DATA: StaffFeedbackData = {
	...EMPTY_COURSE_STUDENT_LIST,
	students: [],
	total: 0,
	documents: [],
	documentNextCursor: null,
	filters: { languages: [], tags: [] },
	activeTags: [],
	defaultTag: null,
	aplusUrl: null
};

export const IDLE_STUDENT_POINTS: StudentPointsState = { isPending: false, isError: false };

export function toStaffFeedbackStudent(
	student: CourseStudentDisplay & { email?: string | null }
): StaffFeedbackStudent {
	return {
		id: student.id,
		name: student.fullName ?? student.username ?? String(student.id),
		email: student.email ?? '',
		tagSlugs: student.tagSlugs ?? [],
		participantPageUrl: student.participantPageUrl
	};
}

export function toStaffFeedbackDocuments(
	documents: StaffFeedbackDocumentSource[],
	students: Map<string, StaffFeedbackStudent>,
	untitled: string
): StaffFeedbackDocument[] {
	return documents.flatMap((document) => {
		const student =
			students.get(String(document.studentId)) ??
			(document.student ? toStaffFeedbackStudent(document.student) : null) ??
			({
				id: document.studentId,
				name: String(document.studentId),
				email: '',
				tagSlugs: [],
				participantPageUrl: null
			} satisfies StaffFeedbackStudent);
		return [
			{
				id: String(document.id),
				docId: document.id,
				title: document.title || untitled,
				student,
				updatedAtMillis: document.updatedAtMillis,
				lastModifiedISO: new Date(document.updatedAtMillis).toISOString(),
				comments: document.commentCount,
				sharedWithStudent: document.sharedWithStudent
			}
		];
	});
}

export function visibleStaffFeedbackStudents(
	loadedStudents: StaffFeedbackStudent[],
	searchResults: StaffFeedbackStudent[],
	query: string,
	selectedStudent: StaffFeedbackStudent | null
): StaffFeedbackStudent[] {
	const visible = [...(query.trim() ? searchResults : loadedStudents)].sort((a, b) =>
		a.name.localeCompare(b.name)
	);
	if (
		!query.trim() &&
		selectedStudent &&
		!visible.some((student) => student.id === selectedStudent.id)
	) {
		visible.push(selectedStudent);
		visible.sort((a, b) => a.name.localeCompare(b.name));
	}
	return visible;
}

export function formatStaffFeedbackDate(iso: string): string {
	const date = new Date(iso);
	if (Number.isNaN(date.getTime())) return iso;
	const pad = (value: number) => String(value).padStart(2, '0');
	return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}
