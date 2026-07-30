import type { GradingQueue, GradingQueueEntry, GradingQueueQuery } from '$lib/grading/queue';
import { SvelteSet } from 'svelte/reactivity';

export type WorkspaceQueueLoader = (
	input: {
		courseId: number;
		exerciseId: number;
	} & GradingQueueQuery
) => Promise<GradingQueue>;

export type PreparedWorkspaceQueuePage = {
	page: GradingQueue;
	index: number;
	studentId: number;
};

export class WorkspaceQueueController {
	readonly #courseId: number;
	readonly #exerciseId: number;
	readonly #loadQueue: WorkspaceQueueLoader;
	#anchorStudentId: number | null;
	#navigationRequest = 0;
	#refreshRequest = 0;
	#searchRequest = 0;
	#searchTimer: ReturnType<typeof setTimeout> | null = null;

	entries = $state<GradingQueueEntry[]>([]);
	previousCursor = $state<string | null>(null);
	nextCursor = $state<string | null>(null);
	summary = $state<GradingQueue['summary']>({
		total: 0,
		unassigned: 0,
		draft: 0,
		ready: 0,
		sent: 0
	});
	filteredTotal = $state(0);
	searchQuery = $state('');
	searchEntries = $state<GradingQueueEntry[]>([]);
	searchTotal = $state(0);
	searchNextCursor = $state<string | null>(null);
	searching = $state(false);
	searchFailed = $state(false);
	loadingPage = $state(false);
	loadFailed = $state(false);

	constructor(
		initial: GradingQueue,
		options: {
			courseId: number;
			exerciseId: number;
			anchorStudentId: number | null;
			loadQueue: WorkspaceQueueLoader;
		}
	) {
		this.#courseId = options.courseId;
		this.#exerciseId = options.exerciseId;
		this.#anchorStudentId = options.anchorStudentId;
		this.#loadQueue = options.loadQueue;
		this.applyNavigationPage(initial);
	}

	get switcherEntries(): GradingQueueEntry[] {
		return this.searchQuery.trim() === '' ? this.entries : this.searchEntries;
	}

	get canMovePrevious(): boolean {
		return this.previousCursor !== null;
	}

	get canMoveNext(): boolean {
		return this.nextCursor !== null;
	}

	setSearch(value: string): void {
		this.searchQuery = value;
		const requestId = ++this.#searchRequest;
		if (this.#searchTimer !== null) clearTimeout(this.#searchTimer);
		this.searchEntries = [];
		this.searchTotal = 0;
		this.searchNextCursor = null;
		this.searchFailed = false;
		if (value.trim() === '') {
			this.searching = false;
			return;
		}
		this.searching = true;
		const search = value.trim();
		this.#searchTimer = setTimeout(() => {
			this.#searchTimer = null;
			void this.runSearch(requestId, search);
		}, 200);
	}

	async prepareAnchor(studentId: number): Promise<PreparedWorkspaceQueuePage | null> {
		const existing = this.entries.findIndex((entry) => entry.studentId === studentId);
		if (existing >= 0) {
			return {
				page: this.navigationSnapshot(),
				index: existing,
				studentId
			};
		}
		const requestId = ++this.#navigationRequest;
		this.loadingPage = true;
		this.loadFailed = false;
		try {
			const page = await this.#loadQueue({
				...this.baseInput(),
				...this.navigationQuery(null, studentId)
			});
			if (requestId !== this.#navigationRequest) return null;
			const index = page.entries.findIndex((entry) => entry.studentId === studentId);
			return index < 0 ? null : { page, index, studentId };
		} catch {
			if (requestId === this.#navigationRequest) this.loadFailed = true;
			return null;
		} finally {
			if (requestId === this.#navigationRequest) this.loadingPage = false;
		}
	}

	commitAnchor(prepared: PreparedWorkspaceQueuePage): number {
		this.#anchorStudentId = prepared.studentId;
		this.applyNavigationPage(prepared.page);
		return this.entries.findIndex((entry) => entry.studentId === prepared.studentId);
	}

	async extend(direction: 'previous' | 'next'): Promise<boolean> {
		const cursor = direction === 'previous' ? this.previousCursor : this.nextCursor;
		if (cursor === null || this.loadingPage) return false;
		const requestId = ++this.#navigationRequest;
		this.loadingPage = true;
		this.loadFailed = false;
		try {
			const page = await this.#loadQueue({
				...this.baseInput(),
				...this.navigationQuery(cursor, this.#anchorStudentId)
			});
			if (requestId !== this.#navigationRequest) return false;
			this.entries =
				direction === 'previous'
					? uniqueEntries([...page.entries, ...this.entries])
					: uniqueEntries([...this.entries, ...page.entries]);
			if (direction === 'previous') this.previousCursor = page.previousCursor;
			else this.nextCursor = page.nextCursor;
			this.summary = page.summary;
			this.filteredTotal = page.filteredTotal;
			return true;
		} catch {
			if (requestId === this.#navigationRequest) this.loadFailed = true;
			return false;
		} finally {
			if (requestId === this.#navigationRequest) this.loadingPage = false;
		}
	}

	/** Interactive loads own loadingPage and the navigation token; a refresh never bumps the token,
	 *  it only yields to in-flight loads and discards its own result once one starts. */
	async refresh(selectedStudentId: number): Promise<void> {
		if (this.loadingPage) return;
		const requestId = ++this.#refreshRequest;
		const navigationRequest = this.#navigationRequest;
		try {
			const page = await this.#loadQueue({
				...this.baseInput(),
				...this.navigationQuery(null, selectedStudentId)
			});
			if (requestId !== this.#refreshRequest) return;
			if (navigationRequest !== this.#navigationRequest) return;
			this.#anchorStudentId = selectedStudentId;
			this.applyNavigationPage(page, selectedStudentId);
		} catch {
			// Periodic refresh is best effort; an interactive load reports failures separately.
		}
	}

	updateEntry(
		studentId: number,
		update: Pick<GradingQueueEntry, 'assessmentStatus' | 'assessmentPoints'>
	): void {
		const index = this.entries.findIndex((entry) => entry.studentId === studentId);
		if (index < 0) return;
		const previousStatus = this.entries[index].assessmentStatus;
		this.entries[index] = { ...this.entries[index], ...update };
		const searchIndex = this.searchEntries.findIndex((entry) => entry.studentId === studentId);
		if (searchIndex >= 0) {
			this.searchEntries[searchIndex] = { ...this.searchEntries[searchIndex], ...update };
		}
		if (previousStatus !== update.assessmentStatus) {
			const nextSummary = { ...this.summary };
			if (previousStatus !== null) {
				const previousKey = statusCountKey(previousStatus);
				nextSummary[previousKey] -= 1;
			}
			if (update.assessmentStatus !== null) {
				const nextKey = statusCountKey(update.assessmentStatus);
				nextSummary[nextKey] += 1;
			}
			this.summary = nextSummary;
		}
	}

	dispose(): void {
		if (this.#searchTimer !== null) clearTimeout(this.#searchTimer);
		this.#navigationRequest += 1;
		this.#searchRequest += 1;
	}

	async loadMoreSearch(): Promise<void> {
		const cursor = this.searchNextCursor;
		const search = this.searchQuery.trim();
		if (cursor === null || search === '' || this.searching) return;
		const requestId = ++this.#searchRequest;
		this.searching = true;
		this.searchFailed = false;
		try {
			const page = await this.#loadQueue({
				...this.baseInput(),
				cursor,
				search,
				sort: 'students',
				direction: 'asc',
				scope: 'workspace'
			});
			if (requestId !== this.#searchRequest || search !== this.searchQuery.trim()) return;
			this.searchEntries = uniqueEntries([...this.searchEntries, ...page.entries]);
			this.searchTotal = page.filteredTotal;
			this.searchNextCursor = page.nextCursor;
		} catch {
			if (requestId === this.#searchRequest) this.searchFailed = true;
		} finally {
			if (requestId === this.#searchRequest) this.searching = false;
		}
	}

	retrySearch(): void {
		const search = this.searchQuery.trim();
		if (search === '') return;
		const requestId = ++this.#searchRequest;
		this.searching = true;
		this.searchFailed = false;
		void this.runSearch(requestId, search);
	}

	private async runSearch(requestId: number, search: string): Promise<void> {
		try {
			const page = await this.#loadQueue({
				...this.baseInput(),
				cursor: null,
				search,
				sort: 'students',
				direction: 'asc',
				scope: 'workspace'
			});
			if (requestId !== this.#searchRequest || search !== this.searchQuery.trim()) return;
			this.searchEntries = page.entries;
			this.searchTotal = page.filteredTotal;
			this.searchNextCursor = page.nextCursor;
		} catch {
			if (requestId === this.#searchRequest) {
				this.searchEntries = [];
				this.searchTotal = 0;
				this.searchNextCursor = null;
				this.searchFailed = true;
			}
		} finally {
			if (requestId === this.#searchRequest) this.searching = false;
		}
	}

	private applyNavigationPage(page: GradingQueue, preserveStudentId: number | null = null): void {
		const preserved =
			preserveStudentId === null
				? null
				: this.entries.find((entry) => entry.studentId === preserveStudentId);
		this.entries = page.entries.map((entry) =>
			entry.studentId === preserveStudentId && preserved
				? {
						...entry,
						assessmentStatus: preserved.assessmentStatus,
						assessmentPoints: preserved.assessmentPoints
					}
				: entry
		);
		this.previousCursor = page.previousCursor;
		this.nextCursor = page.nextCursor;
		this.summary = page.summary;
		this.filteredTotal = page.filteredTotal;
	}

	private baseInput() {
		return { courseId: this.#courseId, exerciseId: this.#exerciseId };
	}

	private navigationSnapshot(): GradingQueue {
		return {
			exerciseId: this.#exerciseId,
			exerciseName: '',
			exerciseMaxPoints: 0,
			entries: this.entries,
			summary: this.summary,
			filteredTotal: this.filteredTotal,
			graderUserIds: [],
			previousCursor: this.previousCursor,
			nextCursor: this.nextCursor
		};
	}

	private navigationQuery(
		cursor: string | null,
		anchorStudentId: number | null
	): GradingQueueQuery {
		return {
			cursor,
			sort: 'student-id',
			direction: 'asc',
			anchorStudentId,
			scope: 'workspace'
		};
	}
}

function statusCountKey(
	status: Exclude<GradingQueueEntry['assessmentStatus'], null>
): 'draft' | 'ready' | 'sent' {
	switch (status) {
		case 'DRAFT':
			return 'draft';
		case 'READY':
			return 'ready';
		case 'SENT':
			return 'sent';
	}
}

function uniqueEntries(entries: GradingQueueEntry[]): GradingQueueEntry[] {
	const seen = new SvelteSet<number>();
	return entries.filter((entry) => {
		if (seen.has(entry.studentId)) return false;
		seen.add(entry.studentId);
		return true;
	});
}
