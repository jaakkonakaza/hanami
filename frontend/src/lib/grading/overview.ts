import type { RubricSummary } from '$lib/grading/rubric-model';
import type { AssessmentStatus } from './queueEntry';

export type AssignmentOverviewEntry = {
	exerciseId: number;
	exerciseTitle: string;
	studentId: number;
	fullName: string | null;
	languageTags: string[];
	assigneeUserId: number;
	assessmentStatus: AssessmentStatus;
};

export type AssignmentOverviewStatus = 'ALL' | 'NOT_STARTED' | 'DRAFT' | 'READY' | 'SENT';

export type AssignmentOverviewPage = {
	items: AssignmentOverviewEntry[];
	total: number;
	previousCursor: string | null;
	nextCursor: string | null;
};

type StatusCounts = {
	notStarted: number;
	draft: number;
	ready: number;
	sent: number;
};

export type ExerciseSummary = StatusCounts & {
	exerciseId: number;
	assigned: number;
	graders: number;
};

type GraderExerciseSummary = {
	exerciseId: number;
	count: number;
	sent: number;
};

export type GraderExerciseWorkload = StatusCounts & {
	userId: number;
	exerciseId: number;
	count: number;
};

export type GradingOverviewSummary = StatusCounts & {
	assigned: number;
};

export type GradingOverviewSnapshot = {
	summary: GradingOverviewSummary;
	exercises: ExerciseSummary[];
	workloads: GraderExerciseWorkload[];
};

export type OverviewExerciseCatalogEntry = {
	exerciseId: number;
	title: string;
	maxPoints: number;
	rubric: RubricSummary | null;
};

export type ExerciseOverview = ExerciseSummary & {
	title: string;
	maxTotal: number;
};

type GraderExerciseLoad = GraderExerciseSummary & {
	title: string;
};

export type GraderWorkload = StatusCounts & {
	userId: number;
	name: string;
	total: number;
	exercises: GraderExerciseLoad[];
};

const emptyStatusCounts = (): StatusCounts => ({
	notStarted: 0,
	draft: 0,
	ready: 0,
	sent: 0
});

export function exerciseOverview(
	catalog: OverviewExerciseCatalogEntry[],
	summaries: ExerciseSummary[]
): ExerciseOverview[] {
	const byExercise = new Map(summaries.map((summary) => [summary.exerciseId, summary]));
	const catalogByExercise = new Map(catalog.map((exercise) => [exercise.exerciseId, exercise]));
	const exerciseIds = new Set([
		...catalog
			.filter((exercise) => exercise.rubric !== null)
			.map((exercise) => exercise.exerciseId),
		...summaries.map((summary) => summary.exerciseId)
	]);

	return [...exerciseIds].map((exerciseId) => {
		const exercise = catalogByExercise.get(exerciseId);
		const summary = byExercise.get(exerciseId);
		return {
			exerciseId,
			title: exercise?.rubric?.title ?? exercise?.title ?? `#${exerciseId}`,
			maxTotal: exercise?.rubric?.maxTotal ?? exercise?.maxPoints ?? 0,
			assigned: summary?.assigned ?? 0,
			graders: summary?.graders ?? 0,
			...(summary ?? emptyStatusCounts())
		};
	});
}

export type GraderViewer = { userId: number; name: string };

export function graderWorkloads(
	staff: { userId: number; role: string; fullName: string | null; username: string }[],
	summaries: GraderExerciseWorkload[],
	catalog: OverviewExerciseCatalogEntry[],
	viewer: GraderViewer | null = null
): GraderWorkload[] {
	const byGrader = new Map<number, GraderExerciseWorkload[]>();
	for (const summary of summaries) {
		const rows = byGrader.get(summary.userId) ?? [];
		rows.push(summary);
		byGrader.set(summary.userId, rows);
	}
	const staffIds = new Set(staff.map((member) => member.userId));
	const graders = [
		...staff
			.filter((member) => member.role === 'ASSISTANT' || byGrader.has(member.userId))
			.map((member) => ({ userId: member.userId, name: member.fullName || member.username })),
		...summaries
			.filter(
				(summary, index) =>
					!staffIds.has(summary.userId) &&
					summaries.findIndex((candidate) => candidate.userId === summary.userId) === index
			)
			.map((summary) => ({
				userId: summary.userId,
				name: viewer?.userId === summary.userId ? viewer.name : `#${summary.userId}`
			}))
	];
	const exerciseTitles = new Map(
		catalog.map((exercise) => [exercise.exerciseId, exercise.rubric?.title ?? exercise.title])
	);

	return graders
		.map(({ userId, name }) => {
			const rows = byGrader.get(userId) ?? [];
			const totals = rows.reduce(
				(total, row) => ({
					total: total.total + row.count,
					notStarted: total.notStarted + row.notStarted,
					draft: total.draft + row.draft,
					ready: total.ready + row.ready,
					sent: total.sent + row.sent
				}),
				{ total: 0, ...emptyStatusCounts() }
			);
			return {
				userId,
				name,
				...totals,
				exercises: rows.map(({ exerciseId, count, sent }) => ({
					exerciseId,
					count,
					sent,
					title: exerciseTitles.get(exerciseId) ?? `#${exerciseId}`
				}))
			};
		})
		.sort((a, b) => b.total - a.total || a.name.localeCompare(b.name));
}
