import { page } from '$app/state';
import type { GradingQueue, GradingQueueEntry, GradingQueueQuery } from '$lib/grading/queue';
import {
	assessmentNeedsReconciliation,
	assessmentRequiresReview,
	assessmentWasRecorded,
	type AssessmentSendResult
} from '$lib/grading/assessment-send-result';
import {
	processReadyAssessmentPages,
	type AssessmentBatchSummary,
	type ReadyAssessmentSendPage
} from '$lib/grading/ready-assessment-pages';
import type { SortDirection, SubmissionSortKey } from '$lib/grading/table-sort';
import { m } from '$lib/paraglide/messages';
import {
	coursePreferenceScope,
	EMPTY_USER_PREFERENCES,
	filterPreference
} from '$lib/settings/preferences';
import { saveFilterPreferences } from '$lib/settings/save-preferences';
import type { ToastState } from '$lib/stores/toast.svelte';
import { untrack } from 'svelte';
import { SvelteMap, SvelteSet } from 'svelte/reactivity';
import {
	assigneeValues,
	beginAssignmentChange,
	createAssignmentEditState,
	replaceAssignmentValues,
	rollbackAssignmentChange
} from './assignment-edits';
import type { GradingSubmissionsPageData } from './submission-page';
import { appendUniquePage } from '$lib/grading/grading-pagination';

const STATUS_FILTERS = ['ALL', 'NOT_STARTED', 'DRAFT', 'READY', 'SENT'] as const;

export type SubmissionQueueOperations = {
	saveAssignments: (input: {
		courseId: number;
		exerciseId: number;
		changes: { studentId: number; assigneeUserId: number | null }[];
	}) => Promise<{ success: boolean }>;
	autoAssign: (input: {
		courseId: number;
		exerciseId: number;
		replaceExisting: boolean;
	}) => Promise<{
		success: boolean;
		changedCount?: number;
	}>;
	loadQueue: (
		input: {
			courseId: number;
			exerciseId: number;
		} & GradingQueueQuery
	) => Promise<GradingQueue>;
	sendAssessment: (input: {
		courseId: number;
		exerciseId: number;
		studentId: number;
		assessmentRevision: 'stored';
	}) => Promise<AssessmentSendResult>;
	sendReadyPage: (input: {
		courseId: number;
		exerciseId: number;
		afterStudentId: number | null;
	}) => Promise<ReadyAssessmentSendPage>;
};

export class SubmissionQueueController {
	readonly data: GradingSubmissionsPageData;
	readonly #toast: ToastState;
	readonly #operations: SubmissionQueueOperations;
	readonly #filterScope: string;
	readonly #persistFilters: boolean;
	readonly #initialAssignees: string[];
	readonly #staffById: SvelteMap<number, GradingSubmissionsPageData['staff'][number]>;
	readonly #claimedTags: SvelteSet<string>;
	#requestSequence = 0;
	#queryTimer: ReturnType<typeof setTimeout> | null = null;
	#assignmentRequests = 0;

	assignmentEdits = $state(createAssignmentEditState(null));
	query = $state('');
	sortKey = $state<SubmissionSortKey>('students');
	sortDirection = $state<SortDirection>('asc');
	activeSortKey = $state<SubmissionSortKey>('students');
	assigneeFilter = $state('all');
	statusFilter = $state<(typeof STATUS_FILTERS)[number]>('ALL');
	autoRunning = $state(false);
	replaceExisting = $state(false);
	autoDialogOpen = $state(false);
	sendingAll = $state(false);
	batchResults = $state<AssessmentBatchSummary | null>(null);
	batchError = $state(false);
	sentIdsByExercise = $state<Record<number, Record<number, true>>>({});
	sendingIdsByExercise = $state<Record<number, Record<number, true>>>({});
	queueEntries = $state<GradingQueueEntry[]>([]);
	exerciseMaxPoints = $state(0);
	queueSummary = $state<GradingQueue['summary']>({
		total: 0,
		unassigned: 0,
		draft: 0,
		ready: 0,
		sent: 0
	});
	filteredTotal = $state(0);
	graderUserIds = $state<number[]>([]);
	previousCursor = $state<string | null>(null);
	nextCursor = $state<string | null>(null);
	queryLoading = $state(false);
	queryFailed = $state(false);
	refreshing = $state(false);
	loadingMore = $state(false);
	loadMoreFailed = $state(false);

	constructor(
		data: GradingSubmissionsPageData,
		toast: ToastState,
		operations: SubmissionQueueOperations
	) {
		this.data = data;
		this.#toast = toast;
		this.#operations = operations;
		this.assignmentEdits = createAssignmentEditState(data.exerciseId);
		this.#staffById = new SvelteMap(data.staff.map((member) => [member.userId, member]));
		this.#claimedTags = new SvelteSet(data.staff.flatMap((member) => member.gradingTags));
		if (data.queue !== null) this.applyPage(data.queue);
		this.#filterScope = coursePreferenceScope('grading-submissions', data.course?.id ?? 0);
		this.#persistFilters = data.preferences !== undefined;
		this.#initialAssignees = [
			'all',
			'unassigned',
			...data.staff.map((member) => String(member.userId))
		];
		const preferences = data.preferences ?? EMPTY_USER_PREFERENCES;
		const preferredAssignee = filterPreference(
			preferences,
			this.#filterScope,
			'assignee',
			this.#initialAssignees,
			'all'
		);
		const urlAssignee = untrack(() => page.url.searchParams.get('assignee'));
		this.assigneeFilter =
			urlAssignee !== null &&
			(this.#initialAssignees.includes(urlAssignee) ||
				this.claimantIds.some((id) => String(id) === urlAssignee))
				? urlAssignee
				: preferredAssignee;
		this.statusFilter = filterPreference(
			preferences,
			this.#filterScope,
			'status',
			STATUS_FILTERS,
			'ALL'
		);
	}

	get slug(): string {
		return this.data.course?.slug ?? '';
	}
	get entries(): GradingQueueEntry[] {
		return this.queueEntries;
	}
	get aplusMaxPoints(): number {
		return this.exerciseMaxPoints;
	}
	get rubricMaxPoints(): number | null {
		return this.data.rubricMaxPoints;
	}
	get sentIds(): Record<number, true> {
		return this.data.exerciseId === null
			? {}
			: (this.sentIdsByExercise[this.data.exerciseId] ?? {});
	}
	get sendingIds(): Record<number, true> {
		return this.data.exerciseId === null
			? {}
			: (this.sendingIdsByExercise[this.data.exerciseId] ?? {});
	}
	get rows(): GradingQueueEntry[] {
		return this.entries.map((entry) =>
			entry.studentId in this.sentIds ? { ...entry, assessmentStatus: 'SENT' as const } : entry
		);
	}
	get assigneeByStudent(): Record<number, number | null> {
		return assigneeValues(this.entries, this.assignmentEdits, this.data.exerciseId);
	}
	get claimantIds(): number[] {
		return [...new SvelteSet(this.graderUserIds.filter((id) => !this.#staffById.has(id)))];
	}
	get assistantsWithoutLanguages() {
		return this.data.staff.filter(
			(member) =>
				member.role === 'ASSISTANT' &&
				member.languages.length === 0 &&
				member.gradingTags.length === 0
		);
	}
	get summary() {
		return this.queueSummary;
	}
	get filteredRows(): GradingQueueEntry[] {
		return this.rows;
	}
	get visibleRows(): GradingQueueEntry[] {
		return this.filteredRows;
	}
	get interactionBusy(): boolean {
		return (
			this.queryLoading ||
			this.refreshing ||
			this.queryFailed ||
			this.sendingAll ||
			this.autoRunning ||
			this.#assignmentRequests > 0 ||
			Object.keys(this.sendingIds).length > 0
		);
	}
	get assigneeOptions() {
		return [
			{ value: 'unassigned', label: m.assignments_unassigned() },
			...this.data.staff.map((member) => ({
				value: String(member.userId),
				label: this.staffLabel(member.userId)
			}))
		];
	}

	effectiveGrader(row: GradingQueueEntry): number | null {
		return this.assigneeByStudent[row.studentId] ?? row.graderUserId ?? null;
	}
	graderName = (userId: number): string => {
		const member = this.#staffById.get(userId);
		if (member) return member.fullName || member.username;
		if (this.data.me?.userId === userId) return this.data.me.fullName || this.data.me.username;
		return `#${userId}`;
	};
	staffLabel(userId: number): string {
		const member = this.#staffById.get(userId);
		if (!member) return String(userId);
		const name = member.fullName || member.username || String(userId);
		const criteria = [...member.languages, ...member.gradingTags];
		return criteria.length > 0 ? `${name} (${criteria.join(', ')})` : name;
	}
	claimedTagsOf = (entry: GradingQueueEntry): string[] =>
		entry.claimedTagSlugs.filter((tag) => this.#claimedTags.has(tag));
	reviewHref = (entry: GradingQueueEntry): string =>
		`/${this.slug}/grading/${this.data.exerciseId}?student=${entry.studentId}`;

	toggleSort(key: SubmissionSortKey): void {
		this.activeSortKey = key;
		if (this.sortKey === key) this.sortDirection = this.sortDirection === 'asc' ? 'desc' : 'asc';
		else {
			this.sortKey = key;
			this.sortDirection = key === 'students' || key === 'assignee' ? 'asc' : 'desc';
		}
		this.startQueryReload();
	}
	setQuery(value: string): void {
		this.query = value;
		this.startQueryReload(250);
	}
	setAssigneeFilter(value: string): void {
		this.assigneeFilter = value;
		this.persistFilterValues();
		this.startQueryReload();
	}
	setStatusFilter(value: string): void {
		if (STATUS_FILTERS.includes(value as (typeof STATUS_FILTERS)[number])) {
			this.statusFilter = value as (typeof STATUS_FILTERS)[number];
			this.persistFilterValues();
			this.startQueryReload();
		}
	}
	async initialize(): Promise<void> {
		if (this.assigneeFilter !== 'all' || this.statusFilter !== 'ALL') {
			this.clearRowsForQuery();
			await this.reload('query');
		}
	}
	dispose(): void {
		if (this.#queryTimer !== null) clearTimeout(this.#queryTimer);
		this.#requestSequence += 1;
	}
	async showMore(): Promise<void> {
		await this.loadMore();
	}

	retryQuery(): void {
		this.clearRowsForQuery();
		void this.reload('query');
	}

	private startQueryReload(delay = 0): void {
		if (this.#queryTimer !== null) {
			clearTimeout(this.#queryTimer);
			this.#queryTimer = null;
		}
		this.clearRowsForQuery();
		if (delay === 0) {
			void this.reload('query');
			return;
		}
		this.#queryTimer = setTimeout(() => {
			this.#queryTimer = null;
			void this.reload('query');
		}, delay);
	}

	private clearRowsForQuery(): void {
		this.#requestSequence += 1;
		this.queryLoading = true;
		this.queryFailed = false;
		this.refreshing = false;
		this.loadingMore = false;
		this.loadMoreFailed = false;
		this.queueEntries = [];
		this.filteredTotal = 0;
		this.previousCursor = null;
		this.nextCursor = null;
	}

	private async loadMore(): Promise<void> {
		const courseId = this.data.course?.id;
		const exerciseId = this.data.exerciseId;
		const cursor = this.nextCursor;
		if (courseId === undefined || exerciseId === null || cursor === null || this.loadingMore)
			return;
		this.loadingMore = true;
		this.loadMoreFailed = false;
		const requestId = ++this.#requestSequence;
		try {
			const page = await this.#operations.loadQueue({
				courseId,
				exerciseId,
				...this.queueQuery(cursor)
			});
			if (requestId !== this.#requestSequence) return;
			this.queueEntries = appendUniquePage(
				this.queueEntries,
				page.entries,
				(entry) => entry.studentId
			);
			this.exerciseMaxPoints = page.exerciseMaxPoints;
			this.queueSummary = page.summary;
			this.filteredTotal = page.filteredTotal;
			this.graderUserIds = page.graderUserIds;
			this.previousCursor = page.previousCursor;
			this.nextCursor = page.nextCursor;
		} catch {
			if (requestId === this.#requestSequence) this.loadMoreFailed = true;
		} finally {
			if (requestId === this.#requestSequence) this.loadingMore = false;
		}
	}

	async reload(kind: 'query' | 'refresh' = 'refresh'): Promise<void> {
		const courseId = this.data.course?.id;
		const exerciseId = this.data.exerciseId;
		if (courseId === undefined || exerciseId === null) return;
		if (this.#queryTimer !== null) {
			clearTimeout(this.#queryTimer);
			this.#queryTimer = null;
		}
		const requestId = ++this.#requestSequence;
		const queryReload = kind === 'query' || this.queryLoading;
		if (queryReload) this.queryLoading = true;
		else this.refreshing = true;
		this.queryFailed = false;
		this.loadingMore = false;
		this.loadMoreFailed = false;
		try {
			const page = await this.#operations.loadQueue({
				courseId,
				exerciseId,
				...this.queueQuery(null)
			});
			if (requestId === this.#requestSequence) this.applyPage(page);
		} catch {
			if (requestId === this.#requestSequence) {
				this.queueEntries = [];
				this.filteredTotal = 0;
				this.previousCursor = null;
				this.nextCursor = null;
				this.queryFailed = true;
			}
		} finally {
			if (requestId === this.#requestSequence) {
				this.queryLoading = false;
				this.refreshing = false;
			}
		}
	}

	private queueQuery(cursor: string | null): GradingQueueQuery {
		const assignee =
			this.assigneeFilter === 'all' || this.assigneeFilter === 'unassigned'
				? this.assigneeFilter
				: Number(this.assigneeFilter);
		return {
			cursor,
			search: this.query.trim(),
			assignee,
			status: this.statusFilter,
			sort: this.sortKey,
			direction: this.sortDirection,
			scope: 'all'
		};
	}

	private applyPage(page: GradingQueue): void {
		this.queueEntries = page.entries;
		this.exerciseMaxPoints = page.exerciseMaxPoints;
		this.queueSummary = page.summary;
		this.filteredTotal = page.filteredTotal;
		this.graderUserIds = page.graderUserIds;
		this.previousCursor = page.previousCursor;
		this.nextCursor = page.nextCursor;
		this.queryFailed = false;
		if (this.data.exerciseId !== null) {
			this.assignmentEdits = replaceAssignmentValues(
				this.assignmentEdits,
				this.data.exerciseId,
				Object.fromEntries(page.entries.map((entry) => [entry.studentId, entry.assigneeUserId]))
			);
		}
	}

	private persistFilterValues(): void {
		if (!this.#persistFilters) return;
		void saveFilterPreferences(this.#filterScope, {
			assignee: this.assigneeFilter,
			status: this.statusFilter
		}).catch(() => {
			this.#toast.error(m.toast_save_failed_title(), m.toast_save_failed_body());
		});
	}

	async changeAssignee(studentId: number, value: string): Promise<void> {
		const exerciseId = this.data.exerciseId;
		if (exerciseId === null || this.interactionBusy) return;
		const next = value === '' ? null : Number(value);
		const update = beginAssignmentChange(
			this.assignmentEdits,
			this.entries,
			exerciseId,
			studentId,
			next
		);
		this.assignmentEdits = update.state;
		this.#assignmentRequests += 1;
		try {
			const { success } = await this.#operations.saveAssignments({
				courseId: this.data.course!.id,
				exerciseId,
				changes: [{ studentId, assigneeUserId: next }]
			});
			if (success) {
				await this.reload();
				return;
			}
			this.rollbackAssignment(update.change);
		} catch {
			this.rollbackAssignment(update.change);
		} finally {
			this.#assignmentRequests -= 1;
		}
	}

	private rollbackAssignment(change: Parameters<typeof rollbackAssignmentChange>[1]): void {
		const rolledBack = rollbackAssignmentChange(this.assignmentEdits, change);
		if (rolledBack === this.assignmentEdits) return;
		this.assignmentEdits = rolledBack;
		this.#toast.error(m.toast_save_failed_title(), m.toast_save_failed_body());
	}

	async runAutoAssign(): Promise<void> {
		const exerciseId = this.data.exerciseId;
		if (exerciseId === null || this.interactionBusy) return;
		this.autoRunning = true;
		try {
			const { success } = await this.#operations.autoAssign({
				courseId: this.data.course!.id,
				exerciseId,
				replaceExisting: this.replaceExisting
			});
			if (!success) {
				this.#toast.error(m.toast_save_failed_title(), m.toast_save_failed_body());
				return;
			}
			await this.reload();
			this.autoDialogOpen = false;
		} catch {
			this.#toast.error(m.toast_save_failed_title(), m.toast_save_failed_body());
		} finally {
			this.autoRunning = false;
		}
	}

	async sendOne(studentId: number): Promise<void> {
		const exerciseId = this.data.exerciseId;
		if (exerciseId === null || this.interactionBusy || studentId in this.sendingIds) return;
		this.sendingIdsByExercise = {
			...this.sendingIdsByExercise,
			[exerciseId]: { ...this.sendingIds, [studentId]: true }
		};
		try {
			const result = await this.#operations.sendAssessment({
				courseId: this.data.course!.id,
				exerciseId,
				studentId,
				assessmentRevision: 'stored'
			});
			if (assessmentWasRecorded(result))
				this.sentIdsByExercise = {
					...this.sentIdsByExercise,
					[exerciseId]: {
						...this.sentIdsByExercise[exerciseId],
						[studentId]: true
					}
				};
			if (assessmentNeedsReconciliation(result))
				this.#toast.info(
					result.status === 'reconciliation-required'
						? m.grading_send_reconciliation_title()
						: m.grading_send_delivery_uncertain_title(),
					result.status === 'reconciliation-required'
						? m.grading_send_reconciliation_warning()
						: m.grading_send_delivery_uncertain_warning()
				);
			else if (result.status === 'failed') {
				this.#toast.error(
					assessmentRequiresReview(result)
						? m.grading_send_review_required_title()
						: m.grading_send_error(),
					assessmentRequiresReview(result) ? m.grading_send_review_required() : result.error
				);
			}
		} catch {
			this.#toast.info(
				m.grading_send_delivery_uncertain_title(),
				m.grading_send_delivery_uncertain_warning()
			);
		} finally {
			await this.reload();
			const { [studentId]: finished, ...rest } = this.sendingIdsByExercise[exerciseId] ?? {};
			void finished;
			this.sendingIdsByExercise = {
				...this.sendingIdsByExercise,
				[exerciseId]: rest
			};
		}
	}

	async sendReady(): Promise<void> {
		const exerciseId = this.data.exerciseId;
		if (exerciseId === null || this.interactionBusy) return;
		this.sendingAll = true;
		this.batchResults = null;
		this.batchError = false;
		try {
			const outcome = await processReadyAssessmentPages(
				(afterStudentId) =>
					this.#operations.sendReadyPage({
						courseId: this.data.course!.id,
						exerciseId,
						afterStudentId
					}),
				(results) => {
					const succeeded = results.filter(assessmentWasRecorded);
					this.sentIdsByExercise = {
						...this.sentIdsByExercise,
						[exerciseId]: {
							...this.sentIdsByExercise[exerciseId],
							...Object.fromEntries(succeeded.map((result) => [result.studentId, true as const]))
						}
					};
				}
			);
			this.batchResults = outcome.summary;
			this.batchError = outcome.error !== null;
		} catch {
			this.batchError = true;
		} finally {
			await this.reload();
			this.sendingAll = false;
		}
	}
}
