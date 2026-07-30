import type {
	StaffFeedbackDocumentSource,
	StaffFeedbackSortKey
} from '$lib/feedback/model/staff-feedbacks';
import type { StaffDocumentPage, StaffDocumentPageLoader } from '$lib/documents/document-page';

export type { StaffDocumentPage, StaffDocumentPageLoader };

export class StaffDocumentPageState {
	items = $state.raw<StaffFeedbackDocumentSource[]>([]);
	nextCursor = $state<string | null>(null);
	sortKey = $state<StaffFeedbackSortKey>('modified');
	sortDirection = $state<'asc' | 'desc'>('desc');
	studentId = $state<number | null>(null);
	loading = $state(false);
	hasError = $state(false);

	#requestId = 0;
	#failedCursor: string | null | undefined;

	constructor(
		private readonly courseId: number,
		initial: StaffDocumentPage,
		private readonly loadPage: StaffDocumentPageLoader,
		initialStudentId: number | null = null
	) {
		this.items = initial.items;
		this.nextCursor = initial.nextCursor;
		this.studentId = initialStudentId;
	}

	async filterByStudent(studentId: number | null): Promise<void> {
		if (this.studentId === studentId) return;
		this.studentId = studentId;
		await this.#reload();
	}

	async toggleSort(sortKey: StaffFeedbackSortKey): Promise<void> {
		if (this.sortKey === sortKey) {
			this.sortDirection = this.sortDirection === 'asc' ? 'desc' : 'asc';
		} else {
			this.sortKey = sortKey;
			this.sortDirection = sortKey === 'title' ? 'asc' : 'desc';
		}
		await this.#reload();
	}

	async loadMore(): Promise<void> {
		if (!this.nextCursor || this.loading) return;
		await this.#load(this.nextCursor, false);
	}

	async retry(): Promise<void> {
		if (!this.hasError || this.loading) return;
		if (this.#failedCursor) await this.#load(this.#failedCursor, false);
		else await this.#reload();
	}

	remove(documentId: string): void {
		this.items = this.items.filter((item) => item.id !== documentId);
	}

	dispose(): void {
		this.#requestId += 1;
	}

	async #reload(): Promise<void> {
		this.items = [];
		this.nextCursor = null;
		await this.#load(undefined, true);
	}

	async #load(cursor: string | undefined, replace: boolean): Promise<void> {
		const requestId = ++this.#requestId;
		this.loading = true;
		this.hasError = false;
		try {
			const page = await this.loadPage({
				courseId: this.courseId,
				...(this.studentId !== null ? { studentId: this.studentId } : {}),
				sort: this.sortKey,
				direction: this.sortDirection,
				...(cursor ? { cursor } : {})
			});
			if (requestId !== this.#requestId) return;
			const prior = replace ? [] : this.items;
			const seenIds = Object.fromEntries(prior.map((item) => [item.id, true]));
			this.items = [...prior, ...page.items.filter((item) => !Object.hasOwn(seenIds, item.id))];
			this.nextCursor = page.nextCursor;
			this.#failedCursor = undefined;
		} catch {
			if (requestId !== this.#requestId) return;
			this.hasError = true;
			this.#failedCursor = cursor ?? null;
		} finally {
			if (requestId === this.#requestId) this.loading = false;
		}
	}
}
