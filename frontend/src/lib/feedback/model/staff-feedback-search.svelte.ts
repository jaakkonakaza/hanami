import { debounced } from '$lib/utils/debounce';
import { MAX_STUDENT_SEARCH_LIMIT } from '$lib/course/student-search';
import {
	IDLE_STUDENT_POINTS,
	toStaffFeedbackStudent,
	visibleStaffFeedbackStudents,
	type StaffFeedbackStudent,
	type StudentPointsState
} from './staff-feedbacks';
import type { StaffFeedbackServices } from './staff-feedback-services';

type DebouncedSearch = (() => void) & { cancel: () => void };

export class StaffFeedbackSearchState {
	query = $state('');
	results = $state<StaffFeedbackStudent[]>([]);
	isSearching = $state(false);
	hasError = $state(false);
	allStudents = $state<StaffFeedbackStudent[] | null>(null);
	loadingAll = $state(false);
	readonly pointsByStudent = $state<Record<number, StudentPointsState>>({});

	readonly #runSearch: DebouncedSearch;
	#requestId = 0;

	constructor(
		private readonly courseId: number,
		private readonly activeTags: () => string[],
		private readonly total: () => number,
		private readonly services: Pick<StaffFeedbackServices, 'searchStudents' | 'loadStudentPoints'>
	) {
		this.#runSearch = debounced(() => void this.search(), 300);
	}

	visible(
		initialStudents: StaffFeedbackStudent[],
		selectedStudent: StaffFeedbackStudent | null
	): StaffFeedbackStudent[] {
		return visibleStaffFeedbackStudents(
			this.allStudents ?? initialStudents,
			this.results,
			this.query,
			selectedStudent
		);
	}

	pointsFor(studentId: number): StudentPointsState {
		return this.pointsByStudent[studentId] ?? IDLE_STUDENT_POINTS;
	}

	async loadPoints(studentId: number): Promise<void> {
		const existing = this.pointsByStudent[studentId];
		if (existing?.data || existing?.isPending) return;
		this.pointsByStudent[studentId] = { isPending: true, isError: false };
		try {
			const data = await this.services.loadStudentPoints({ courseId: this.courseId, studentId });
			this.pointsByStudent[studentId] = { data, isPending: false, isError: false };
		} catch {
			this.pointsByStudent[studentId] = { isPending: false, isError: true };
		}
	}

	update(value: string): void {
		this.query = value;
		this.hasError = false;
		this.#requestId += 1;
		if (!value.trim()) {
			this.clear();
			return;
		}
		this.isSearching = true;
		this.#runSearch();
	}

	clear(): void {
		this.#runSearch.cancel();
		this.#requestId += 1;
		this.query = '';
		this.results = [];
		this.isSearching = false;
		this.hasError = false;
	}

	resetLoadedStudents(): void {
		this.allStudents = null;
	}

	async showAll(): Promise<void> {
		if (this.total() > MAX_STUDENT_SEARCH_LIMIT) return;
		this.loadingAll = true;
		this.hasError = false;
		try {
			const result = await this.services.searchStudents({
				courseId: this.courseId,
				q: '',
				tags: this.sortedTags(),
				limit: this.total()
			});
			this.allStudents = result.students.map(toStaffFeedbackStudent);
		} catch {
			this.hasError = true;
		} finally {
			this.loadingAll = false;
		}
	}

	dispose(): void {
		this.#requestId += 1;
		this.#runSearch.cancel();
	}

	private sortedTags(): string[] {
		return [...this.activeTags()].sort();
	}

	private async search(): Promise<void> {
		const requestId = ++this.#requestId;
		this.hasError = false;
		try {
			const result = await this.services.searchStudents({
				courseId: this.courseId,
				q: this.query.trim(),
				tags: this.sortedTags()
			});
			if (requestId === this.#requestId) {
				this.results = result.students.map(toStaffFeedbackStudent);
			}
		} catch {
			if (requestId === this.#requestId) this.hasError = true;
		} finally {
			if (requestId === this.#requestId) this.isSearching = false;
		}
	}
}
