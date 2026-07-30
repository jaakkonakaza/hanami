import type {
	AssignmentOverviewEntry,
	AssignmentOverviewPage,
	AssignmentOverviewStatus
} from './overview';
import { SvelteSet } from 'svelte/reactivity';

export type AssignmentOverviewLoader = (input: {
	courseId: number;
	cursor: string | null;
	search: string;
	status: AssignmentOverviewStatus;
}) => Promise<AssignmentOverviewPage>;

export class AssignmentOverviewController {
	readonly #courseId: number;
	readonly #loadPage: AssignmentOverviewLoader;
	#requestSequence = 0;
	#searchTimer: ReturnType<typeof setTimeout> | null = null;

	assignments = $state<AssignmentOverviewEntry[]>([]);
	total = $state(0);
	previousCursor = $state<string | null>(null);
	nextCursor = $state<string | null>(null);
	query = $state('');
	status = $state<AssignmentOverviewStatus>('ALL');
	queryLoading = $state(false);
	queryFailed = $state(false);
	loadingMore = $state(false);
	loadMoreFailed = $state(false);

	constructor(
		initial: AssignmentOverviewPage,
		options: {
			courseId: number;
			status: AssignmentOverviewStatus;
			loadPage: AssignmentOverviewLoader;
		}
	) {
		this.#courseId = options.courseId;
		this.#loadPage = options.loadPage;
		this.status = options.status;
		this.applyPage(initial);
	}

	setQuery(value: string): void {
		this.query = value;
		this.clearForQuery();
		this.#searchTimer = setTimeout(() => {
			this.#searchTimer = null;
			void this.loadQuery();
		}, 250);
	}

	setStatus(value: AssignmentOverviewStatus): void {
		this.status = value;
		this.clearForQuery();
		void this.loadQuery();
	}

	async initialize(): Promise<void> {
		if (this.status !== 'ALL') {
			this.clearForQuery();
			await this.loadQuery();
		}
	}

	async loadMore(): Promise<void> {
		const cursor = this.nextCursor;
		if (cursor === null || this.queryLoading || this.loadingMore) return;
		const requestId = ++this.#requestSequence;
		this.loadingMore = true;
		this.loadMoreFailed = false;
		try {
			const page = await this.fetchPage(cursor);
			if (requestId !== this.#requestSequence) return;
			const existing = new SvelteSet(
				this.assignments.map((entry) => `${entry.exerciseId}:${entry.studentId}`)
			);
			this.assignments = [
				...this.assignments,
				...page.items.filter((entry) => !existing.has(`${entry.exerciseId}:${entry.studentId}`))
			];
			this.total = page.total;
			this.nextCursor = page.nextCursor;
		} catch {
			if (requestId === this.#requestSequence) this.loadMoreFailed = true;
		} finally {
			if (requestId === this.#requestSequence) this.loadingMore = false;
		}
	}

	async reload(): Promise<void> {
		this.clearForQuery();
		await this.loadQuery();
	}

	dispose(): void {
		if (this.#searchTimer !== null) clearTimeout(this.#searchTimer);
		this.#requestSequence += 1;
	}

	private clearForQuery(): void {
		if (this.#searchTimer !== null) {
			clearTimeout(this.#searchTimer);
			this.#searchTimer = null;
		}
		this.#requestSequence += 1;
		this.assignments = [];
		this.total = 0;
		this.previousCursor = null;
		this.nextCursor = null;
		this.queryLoading = true;
		this.queryFailed = false;
		this.loadingMore = false;
		this.loadMoreFailed = false;
	}

	private async loadQuery(): Promise<void> {
		const requestId = ++this.#requestSequence;
		this.queryLoading = true;
		this.queryFailed = false;
		try {
			const page = await this.fetchPage(null);
			if (requestId !== this.#requestSequence) return;
			this.applyPage(page);
		} catch {
			if (requestId === this.#requestSequence) this.queryFailed = true;
		} finally {
			if (requestId === this.#requestSequence) this.queryLoading = false;
		}
	}

	private fetchPage(cursor: string | null): Promise<AssignmentOverviewPage> {
		return this.#loadPage({
			courseId: this.#courseId,
			cursor,
			search: this.query.trim(),
			status: this.status
		});
	}

	private applyPage(page: AssignmentOverviewPage): void {
		this.assignments = page.items;
		this.total = page.total;
		this.previousCursor = page.previousCursor;
		this.nextCursor = page.nextCursor;
	}
}
