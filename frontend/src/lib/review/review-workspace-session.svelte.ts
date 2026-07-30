import { untrack } from 'svelte';
import type { StreamedRegion, StreamedRegionSource } from '$lib/navigation/streamed-region';
import type { ReviewState } from './review-state.svelte';
import type { ReviewDocumentSummary, ReviewWorkspaceData } from './review-workspace';
import type { StaffDocumentPageLoader } from '$lib/documents/document-page';

/**
 * Runs `apply` with the source's outcome, always in a microtask: settled sources apply on the next
 * tick and streamed ones on arrival, so both branches land outside the effect flush that subscribed
 * them. Applying inside the flush would loop, because applying a tree reads the state it writes.
 */
function onRegion<T>(source: StreamedRegionSource<T>, apply: (region: StreamedRegion<T>) => void) {
	const settled = source.result;
	if (settled) void Promise.resolve().then(() => apply(settled));
	else source.promise.then(apply, () => undefined);
}

export class ReviewWorkspaceSession {
	studentName = $state<string | null | undefined>();
	documents = $state<ReviewDocumentSummary[]>([]);
	documentNextCursor = $state<string | null>(null);
	documentsLoading = $state(false);
	documentsLoadError = $state(false);
	#data = $state.raw({} as ReviewWorkspaceData);
	#documentRequestId = 0;

	constructor(
		data: ReviewWorkspaceData,
		private readonly review: ReviewState
	) {
		this.#data = data;
		// The server render needs the settled regions applied synchronously; effects only run in the
		// browser, where the first run reapplies the same values.
		untrack(() => {
			const name = data.studentNameRegion.result;
			this.studentName = name ? (name.ok ? name.value : null) : undefined;
			const documents = data.documentsRegion.result;
			this.documents = documents?.ok ? documents.value.items : [];
			this.documentNextCursor = documents?.ok ? documents.value.nextCursor : null;
			const studentWeeks = data.studentWeeksRegion.result;
			const weeks = data.weeksRegion.result;
			if (studentWeeks?.ok) review.setTree(studentWeeks.value, true);
			else if (weeks?.ok) review.setTree(weeks.value, false);
			if (review.treeLoaded) review.seedExpansionFromBlocks();
		});
		this.#loadIdentity();
		this.#loadCourseStructure();
	}

	sync(data: ReviewWorkspaceData): void {
		if (this.#data !== data) this.#data = data;
	}

	async loadMoreDocuments(loadPage: StaffDocumentPageLoader): Promise<void> {
		const cursor = this.documentNextCursor;
		const courseId = this.#data.course?.id;
		const studentId = Number(this.#data.studentId);
		if (
			!cursor ||
			!courseId ||
			!Number.isSafeInteger(studentId) ||
			studentId <= 0 ||
			this.documentsLoading
		) {
			return;
		}
		const requestId = ++this.#documentRequestId;
		this.documentsLoading = true;
		this.documentsLoadError = false;
		try {
			const page = await loadPage({
				courseId,
				studentId,
				sort: 'modified',
				direction: 'desc',
				cursor
			});
			if (requestId !== this.#documentRequestId) return;
			const ids = Object.fromEntries(this.documents.map((document) => [document.id, true]));
			this.documents = [
				...this.documents,
				...page.items.filter((document) => !Object.hasOwn(ids, document.id))
			];
			this.documentNextCursor = page.nextCursor;
		} catch {
			if (requestId === this.#documentRequestId) this.documentsLoadError = true;
		} finally {
			if (requestId === this.#documentRequestId) this.documentsLoading = false;
		}
	}

	#loadIdentity(): void {
		$effect(() => {
			const data = this.#data;
			this.#documentRequestId += 1;
			this.documentsLoading = false;
			this.documentsLoadError = false;
			let active = true;
			onRegion(data.studentNameRegion, (name) => {
				if (active) this.studentName = name.ok ? name.value : null;
			});
			onRegion(data.documentsRegion, (documents) => {
				if (!active || !documents.ok) return;
				this.#documentRequestId += 1;
				this.documents = documents.value.items;
				this.documentNextCursor = documents.value.nextCursor;
				this.documentsLoading = false;
				this.documentsLoadError = false;
			});
			return () => {
				active = false;
			};
		});
	}

	#loadCourseStructure(): void {
		$effect(() => {
			const data = this.#data;
			let active = true;
			let enriched = false;
			// Applied before the plain weeks, so a settled student tree cannot be downgraded.
			onRegion(data.studentWeeksRegion, (weeks) => {
				if (!active || !weeks.ok) return;
				enriched = true;
				this.review.setTree(weeks.value, true);
				this.review.seedExpansionFromBlocks();
			});
			onRegion(data.weeksRegion, (weeks) => {
				if (!active || enriched || !weeks.ok) return;
				this.review.setTree(weeks.value, false);
				this.review.seedExpansionFromBlocks();
			});
			// Both regions failing must still let the tree leave its skeleton, so it can show empty.
			void Promise.allSettled([data.weeksRegion.promise, data.studentWeeksRegion.promise]).then(
				() => {
					if (active && !this.review.treeLoaded) this.review.setTree([], false);
				}
			);
			return () => {
				active = false;
			};
		});
	}
}
