import type { ExerciseOverview } from './overview';
import type { AssessmentStatus } from './queueEntry';

export type SortDirection = 'asc' | 'desc';

export type ExerciseSortKey =
	| 'exercise'
	| 'assigned'
	| 'notStarted'
	| 'draft'
	| 'ready'
	| 'sent'
	| 'graders';

export type SubmissionSortKey = 'students' | 'submission' | 'points' | 'assignee' | 'status';

type SubmissionSortRow = {
	submissionTime: string | null;
	assessmentPoints: number | null;
	assessmentStatus: AssessmentStatus;
};

function directional(comparison: number, direction: SortDirection): number {
	return direction === 'asc' ? comparison : -comparison;
}

function optionalNumber(a: number | null, b: number | null, direction: SortDirection): number {
	if (a === null && b === null) return 0;
	if (a === null) return 1;
	if (b === null) return -1;
	return directional(a - b, direction);
}

function optionalText(a: string, b: string, direction: SortDirection): number {
	if (!a && !b) return 0;
	if (!a) return 1;
	if (!b) return -1;
	return directional(a.localeCompare(b), direction);
}

function timestamp(value: string | null): number | null {
	if (value === null) return null;
	const parsed = new Date(value).getTime();
	return Number.isNaN(parsed) ? null : parsed;
}

function statusRank(status: AssessmentStatus): number {
	if (status === 'DRAFT') return 1;
	if (status === 'READY') return 2;
	if (status === 'SENT') return 3;
	return 0;
}

export function sortExerciseRows(
	rows: ExerciseOverview[],
	key: ExerciseSortKey,
	direction: SortDirection
): ExerciseOverview[] {
	return [...rows].sort((a, b) => {
		const comparison = key === 'exercise' ? a.title.localeCompare(b.title) : a[key] - b[key];
		return directional(comparison, direction) || a.title.localeCompare(b.title);
	});
}

export function sortSubmissionRows<T extends SubmissionSortRow>(
	rows: T[],
	key: SubmissionSortKey,
	direction: SortDirection,
	studentName: (row: T) => string,
	assigneeName: (row: T) => string
): T[] {
	return [...rows].sort((a, b) => {
		let comparison: number;
		if (key === 'students') {
			comparison = directional(studentName(a).localeCompare(studentName(b)), direction);
		} else if (key === 'submission') {
			comparison = optionalNumber(
				timestamp(a.submissionTime),
				timestamp(b.submissionTime),
				direction
			);
		} else if (key === 'points') {
			comparison = optionalNumber(a.assessmentPoints, b.assessmentPoints, direction);
		} else if (key === 'assignee') {
			comparison = optionalText(assigneeName(a), assigneeName(b), direction);
		} else {
			comparison = optionalNumber(
				a.assessmentStatus === null ? null : statusRank(a.assessmentStatus),
				b.assessmentStatus === null ? null : statusRank(b.assessmentStatus),
				direction
			);
		}
		return comparison || studentName(a).localeCompare(studentName(b));
	});
}
