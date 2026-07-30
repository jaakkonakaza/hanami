import * as v from 'valibot';
import type { FetchContext } from '$lib/server/backend';
import {
	backendOperation,
	backendResponseError,
	createBackendClient,
	validateBackendData
} from '$lib/server/backend-client';
import { nonNegativeSafeIntegerSchema, positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
import { positiveSafeIntegerCursorSchema } from '$lib/http/pagination-schema';
import { MAX_STUDENT_SEARCH_LIMIT, MAX_STUDENT_SEARCH_PAGE_SIZE } from '$lib/course/student-search';
import { COURSE_STRUCTURE_LIMITS } from '$lib/course/course-structure-limits';
import { STUDENT_ROSTER_LIMITS } from '$lib/course/student-roster-limits';
import { courseStudentSchema } from '$lib/course/model/student-schema';
import { courseTagsSchema } from './course-response-schema.server';
import {
	getCoursesCourseIdStudents,
	getCoursesCourseIdStudentsStudentIdPoints,
	getCoursesCourseIdUsertags
} from '$lib/server/generated/backend-api';

const searchResult = v.object({
	students: v.pipe(v.array(courseStudentSchema), v.maxLength(MAX_STUDENT_SEARCH_PAGE_SIZE)),
	total: v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(STUDENT_ROSTER_LIMITS.students)),
	nextCursor: v.nullable(positiveSafeIntegerCursorSchema),
	fetchedAtMillis: positiveSafeIntegerSchema,
	freshness: v.picklist(['fresh', 'stale']),
	refreshing: v.boolean()
});
const aggregatePointsSchema = v.pipe(
	nonNegativeSafeIntegerSchema,
	v.maxValue(COURSE_STRUCTURE_LIMITS.exercises * MAX_GRADING_POINTS)
);
const points = v.object({
	points: aggregatePointsSchema,
	maxPoints: aggregatePointsSchema,
	difficulties: v.pipe(
		v.array(
			v.object({
				difficulty: v.pipe(
					v.string(),
					v.nonEmpty(),
					v.maxLength(COURSE_STRUCTURE_LIMITS.difficultyNameChars)
				),
				points: aggregatePointsSchema,
				maxPoints: aggregatePointsSchema
			})
		),
		v.maxLength(COURSE_STRUCTURE_LIMITS.difficulties),
		v.check(
			(difficulties) =>
				difficulties.every(
					({ difficulty }, index) => index === 0 || difficulty > difficulties[index - 1].difficulty
				),
			'Difficulty names must be strictly ordered and unique'
		)
	)
});
export async function searchCourseStudents(
	ctx: FetchContext,
	courseId: number,
	query: { q: string; tags?: string[]; limit: number }
) {
	if (
		!Number.isSafeInteger(query.limit) ||
		query.limit < 1 ||
		query.limit > MAX_STUDENT_SEARCH_LIMIT
	) {
		throw new RangeError(`Student search limit must be between 1 and ${MAX_STUDENT_SEARCH_LIMIT}`);
	}

	const client = createBackendClient(ctx);
	const students: v.InferOutput<typeof courseStudentSchema>[] = [];
	const seenIds = new Set<number>();
	let cursor: string | undefined;
	let total: number | undefined;
	let fetchedAtMillis: number | undefined;
	let freshness: v.InferOutput<typeof searchResult>['freshness'] = 'fresh';
	let refreshing = false;

	while (students.length < query.limit) {
		const pageLimit = Math.min(MAX_STUDENT_SEARCH_PAGE_SIZE, query.limit - students.length);
		const { data, error, response } = await backendOperation(
			getCoursesCourseIdStudents({
				client,
				path: { courseId },
				query: {
					q: query.q,
					limit: pageLimit,
					...(cursor ? { cursor } : {}),
					...(query.tags?.length ? { tag: query.tags } : {})
				}
			})
		);
		if (!data) throw backendResponseError(error, response);
		const page = validateBackendData(response, () => {
			const parsed = v.parse(searchResult, data);
			requireValidStudentPage(parsed, cursor, pageLimit, seenIds, total, fetchedAtMillis);
			return parsed;
		});
		page.students.forEach((candidate) => {
			seenIds.add(candidate.id);
			students.push(candidate);
		});
		total ??= page.total;
		fetchedAtMillis ??= page.fetchedAtMillis;
		if (page.freshness === 'stale') freshness = 'stale';
		refreshing ||= page.refreshing;
		if (page.nextCursor === null) break;
		cursor = page.nextCursor;
	}

	if (total === undefined || fetchedAtMillis === undefined) {
		throw new TypeError('Student search completed without a backend page');
	}
	return {
		students,
		total,
		fetchedAtMillis,
		freshness,
		refreshing
	};
}

function requireValidStudentPage(
	page: v.InferOutput<typeof searchResult>,
	cursor: string | undefined,
	pageLimit: number,
	seenIds: ReadonlySet<number>,
	expectedTotal: number | undefined,
	expectedFetchedAtMillis: number | undefined
): void {
	const afterId = cursor === undefined ? 0 : Number(cursor);
	let previousId = afterId;
	for (const candidate of page.students) {
		if (candidate.id <= previousId || seenIds.has(candidate.id)) {
			throw new TypeError('Student page is not strictly ordered after its cursor');
		}
		previousId = candidate.id;
	}
	if (page.students.length > pageLimit) {
		throw new TypeError('Student page exceeds its requested limit');
	}
	if (page.nextCursor !== null) {
		if (
			page.students.length !== pageLimit ||
			page.nextCursor !== String(page.students.at(-1)?.id)
		) {
			throw new TypeError('Student page cursor does not match the last complete-page item');
		}
	}
	if (
		page.total < seenIds.size + page.students.length ||
		(expectedTotal !== undefined && page.total !== expectedTotal)
	) {
		throw new TypeError('Student page total is inconsistent');
	}
	if (expectedFetchedAtMillis !== undefined && page.fetchedAtMillis !== expectedFetchedAtMillis) {
		throw new TypeError('Student pages do not belong to the same roster snapshot');
	}
}

export async function getCourseStudentPoints(
	ctx: FetchContext,
	courseId: number,
	studentId: number
) {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdStudentsStudentIdPoints({
			client: createBackendClient(ctx),
			path: { courseId, studentId }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(points, data));
}

export async function getCourseUserTags(ctx: FetchContext, courseId: number) {
	const { data, error, response } = await backendOperation(
		getCoursesCourseIdUsertags({
			client: createBackendClient(ctx),
			path: { courseId }
		})
	);
	if (!data) throw backendResponseError(error, response);
	return validateBackendData(response, () => v.parse(courseTagsSchema, data));
}
