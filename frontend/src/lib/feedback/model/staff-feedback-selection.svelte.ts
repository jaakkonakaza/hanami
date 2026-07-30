import type { StaffFeedbackMobilePane, StaffFeedbackStudent } from './staff-feedbacks';

export class StaffFeedbackSelectionState {
	selectedStudentId = $state<number | null>(null);
	lastSelected = $state<StaffFeedbackStudent | null>(null);
	mobilePane = $state<StaffFeedbackMobilePane>('students');

	constructor(
		initialStudentId: number | null,
		private readonly updateHistory: (studentId: number | null) => void
	) {
		this.selectedStudentId = initialStudentId;
		this.mobilePane = initialStudentId === null ? 'students' : 'documents';
	}

	synchronize(studentId: number | null): void {
		this.selectedStudentId = studentId;
		this.mobilePane = studentId === null ? 'students' : 'documents';
	}

	selected(studentsById: ReadonlyMap<string, StaffFeedbackStudent>): StaffFeedbackStudent | null {
		if (this.selectedStudentId === null) return null;
		return (
			studentsById.get(String(this.selectedStudentId)) ??
			(this.lastSelected?.id === this.selectedStudentId ? this.lastSelected : null)
		);
	}

	showDocuments(student: StaffFeedbackStudent): void {
		this.lastSelected = student;
		this.mobilePane = 'documents';
		this.selectedStudentId = student.id;
		this.updateHistory(student.id);
	}

	toggle(student: StaffFeedbackStudent): void {
		if (this.selectedStudentId === student.id) this.clear();
		else this.showDocuments(student);
	}

	clear(): void {
		this.selectedStudentId = null;
		this.mobilePane = 'students';
		this.updateHistory(null);
	}
}
