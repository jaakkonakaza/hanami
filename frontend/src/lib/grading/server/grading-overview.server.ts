import * as v from 'valibot';
import type { FetchContext } from '$lib/server/backend';
import {
	backendOperation,
	backendResponseError,
	createBackendClient,
	validateBackendData
} from '$lib/server/backend-client';
import type { Course } from '$lib/course/model/course';
import { courseLang, getCourseStaff } from '$lib/course/course.server';
import { nonNegativeSafeIntegerSchema, positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { boundedPageItems, nullablePageCursor } from '$lib/http/pagination-schema';
import {
	gradingCursorSchema,
	GRADING_PAGE_LIMIT,
	GRADING_PAGE_MAX_LIMIT
} from '$lib/grading/grading-pagination';
import { listRubricExerciseCatalog } from './rubric-api.server';
import {
	getCoursesCourseIdGradingAssignments,
	getCoursesCourseIdGradingOverview
} from '$lib/server/generated/backend-api';
import type {
	AssignmentOverviewPage,
	AssignmentOverviewStatus,
	GradingOverviewSnapshot
} from '../overview';
import {
	MAX_GRADING_OVERVIEW_EXERCISES,
	MAX_GRADING_OVERVIEW_WORKLOADS,
	MAX_GRADING_QUERY_ENTRIES,
	MAX_GRADING_QUEUE_LANGUAGE_TAGS,
	MAX_GRADING_QUEUE_MEMBER_NAME_CHARS
} from '../grading-limits';
import { LANGUAGE_SLUG } from '$lib/course/course-configuration-validation';
import { RUBRIC_LIMITS } from '../rubric-limits';

const status = v.picklist(['DRAFT', 'READY', 'SENT']);
const boundedCount = v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(MAX_GRADING_QUERY_ENTRIES));
const languageTags = v.pipe(
	v.array(v.pipe(v.string(), v.regex(LANGUAGE_SLUG))),
	v.maxLength(MAX_GRADING_QUEUE_LANGUAGE_TAGS),
	v.check((tags) => new Set(tags).size === tags.length, 'Language tags must be unique')
);
const assignment = v.object({
	exerciseId: positiveSafeIntegerSchema,
	exerciseTitle: v.pipe(v.string(), v.nonEmpty(), v.maxLength(RUBRIC_LIMITS.titleChars)),
	studentId: positiveSafeIntegerSchema,
	fullName: v.nullable(v.pipe(v.string(), v.maxLength(MAX_GRADING_QUEUE_MEMBER_NAME_CHARS))),
	languageTags,
	assigneeUserId: positiveSafeIntegerSchema,
	assessmentStatus: v.nullable(status)
});
const counts = {
	notStarted: boundedCount,
	draft: boundedCount,
	ready: boundedCount,
	sent: boundedCount
};
const assignmentPageSchema = v.pipe(
	v.object({
		items: boundedPageItems(assignment, GRADING_PAGE_MAX_LIMIT),
		total: boundedCount,
		previousCursor: nullablePageCursor(gradingCursorSchema),
		nextCursor: nullablePageCursor(gradingCursorSchema)
	}),
	v.check(
		({ items }) =>
			new Set(items.map(({ exerciseId, studentId }) => `${exerciseId}:${studentId}`)).size ===
			items.length,
		'Assignment overview entries must be unique'
	),
	v.check(({ items, total }) => items.length <= total, 'Assignment page exceeds its total')
);
const exerciseSummarySchema = v.pipe(
	v.object({
		exerciseId: positiveSafeIntegerSchema,
		assigned: boundedCount,
		graders: boundedCount,
		...counts
	}),
	v.check(
		({ assigned, graders, notStarted, draft, ready, sent }) =>
			graders <= assigned && notStarted + draft + ready + sent === assigned,
		'Exercise overview counts must be consistent'
	)
);
const workloadSchema = v.pipe(
	v.object({
		userId: positiveSafeIntegerSchema,
		exerciseId: positiveSafeIntegerSchema,
		count: boundedCount,
		...counts
	}),
	v.check(
		({ count, notStarted, draft, ready, sent }) => notStarted + draft + ready + sent === count,
		'Workload counts must be consistent'
	)
);
const overviewSchema = v.pipe(
	v.object({
		summary: v.object({
			assigned: boundedCount,
			...counts
		}),
		exercises: v.pipe(v.array(exerciseSummarySchema), v.maxLength(MAX_GRADING_OVERVIEW_EXERCISES)),
		workloads: v.pipe(v.array(workloadSchema), v.maxLength(MAX_GRADING_OVERVIEW_WORKLOADS))
	}),
	v.check(
		({ summary }) =>
			summary.notStarted + summary.draft + summary.ready + summary.sent === summary.assigned,
		'Overview counts must be consistent'
	),
	v.check(
		({ exercises }) =>
			new Set(exercises.map(({ exerciseId }) => exerciseId)).size === exercises.length,
		'Overview exercise IDs must be unique'
	),
	v.check(
		({ workloads }) =>
			new Set(workloads.map(({ userId, exerciseId }) => `${userId}:${exerciseId}`)).size ===
			workloads.length,
		'Overview workload keys must be unique'
	),
	v.check(
		({ summary, exercises, workloads }) =>
			exercises.reduce((total, exercise) => total + exercise.assigned, 0) === summary.assigned &&
			workloads.reduce((total, workload) => total + workload.count, 0) === summary.assigned,
		'Overview aggregates must match its summary'
	)
);

export type AssignmentOverviewPageQuery = {
	cursor?: string | null;
	search?: string;
	status?: AssignmentOverviewStatus;
};

export async function loadAssignmentOverviewPage(
	ctx: FetchContext,
	courseId: number,
	query: AssignmentOverviewPageQuery = {}
) {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdGradingAssignments({
			client: createBackendClient(ctx),
			path: { courseId },
			query: {
				assignee: 'me',
				limit: GRADING_PAGE_LIMIT,
				cursor: query.cursor ?? undefined,
				search: query.search || undefined,
				status: query.status
			}
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(assignmentPageSchema, data));
}

async function loadGradingOverviewSnapshot(
	ctx: FetchContext,
	courseId: number
): Promise<GradingOverviewSnapshot> {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdGradingOverview({
			client: createBackendClient(ctx),
			path: { courseId }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(overviewSchema, data));
}

export async function loadGradingOverview(ctx: FetchContext, course: Course) {
	const courseId = course.id;
	if (course.role !== 'TEACHER') {
		const assigned = await loadAssignmentOverviewPage(ctx, courseId);
		return {
			catalog: [],
			assigned,
			overview: emptyOverview(),
			staff: []
		};
	}

	const lang = courseLang(course);
	const [catalog, overview, staff] = await Promise.all([
		listRubricExerciseCatalog(ctx, courseId, lang),
		loadGradingOverviewSnapshot(ctx, courseId),
		getCourseStaff(ctx, courseId)
	]);
	return {
		catalog: catalog.map((exercise) => ({
			exerciseId: exercise.id,
			title: exercise.name[lang] ?? exercise.name.en ?? `#${exercise.id}`,
			maxPoints: exercise.maxPoints,
			rubric: exercise.rubric
		})),
		assigned: emptyAssignmentPage(),
		overview,
		staff
	};
}

function emptyAssignmentPage(): AssignmentOverviewPage {
	return { items: [], total: 0, previousCursor: null, nextCursor: null };
}

function emptyOverview(): GradingOverviewSnapshot {
	return {
		summary: { assigned: 0, notStarted: 0, draft: 0, ready: 0, sent: 0 },
		exercises: [],
		workloads: []
	};
}
