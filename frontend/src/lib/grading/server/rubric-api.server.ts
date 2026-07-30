import type { Rubric, RubricExerciseOption, VersionedRubric } from '$lib/grading/rubric-model';
import { localizedName } from '$lib/course/model/localized-name';
import type { FetchContext } from '$lib/server/backend';
import {
	backendFailure,
	backendOperation,
	backendResponseError,
	createBackendClient,
	validateBackendData
} from '$lib/server/backend-client';
import { rubricSchema } from '$lib/grading/rubric-schema';
import type { RequestFailure } from '$lib/http/request-failure';
import { parseStrongRevisionEtag } from '$lib/http/revision';
import { nonNegativeSafeIntegerSchema, positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { COURSE_STRUCTURE_LIMITS } from '$lib/course/course-structure-limits';
import { RUBRIC_LIMITS } from '$lib/grading/rubric-limits';
import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
import * as v from 'valibot';
import {
	deleteCoursesCourseIdRubricsExerciseId,
	getCoursesCourseIdRubricExercises,
	getCoursesCourseIdRubricsExerciseId,
	putCoursesCourseIdRubricsExerciseId
} from '$lib/server/generated/backend-api';

const rubricSummarySchema = v.object({
	exerciseId: positiveSafeIntegerSchema,
	title: v.pipe(v.string(), v.nonEmpty(), v.maxLength(RUBRIC_LIMITS.titleChars)),
	maxTotal: v.pipe(nonNegativeSafeIntegerSchema, v.minValue(1), v.maxValue(MAX_GRADING_POINTS)),
	revision: positiveSafeIntegerSchema,
	updatedAtMillis: positiveSafeIntegerSchema,
	type: v.picklist(['matrix', 'points', 'scale']),
	aggregation: v.picklist(['sum', 'average'])
});

const rubricExerciseCatalogSchema = v.object({
	exercises: v.pipe(
		v.array(
			v.pipe(
				v.object({
					exerciseId: positiveSafeIntegerSchema,
					name: v.pipe(
						v.string(),
						v.nonEmpty(),
						v.maxLength(COURSE_STRUCTURE_LIMITS.exerciseNameChars)
					),
					weekName: v.pipe(
						v.string(),
						v.nonEmpty(),
						v.maxLength(COURSE_STRUCTURE_LIMITS.weekNameChars)
					),
					maxPoints: v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(MAX_GRADING_POINTS)),
					rubric: v.nullable(rubricSummarySchema)
				}),
				v.check(
					(exercise) =>
						exercise.rubric === null || exercise.rubric.exerciseId === exercise.exerciseId,
					'rubric summary belongs to another exercise'
				)
			)
		),
		v.maxLength(COURSE_STRUCTURE_LIMITS.exercises),
		v.check(
			(exercises) =>
				new Set(exercises.map(({ exerciseId }) => exerciseId)).size === exercises.length,
			'Exercise IDs must be unique'
		)
	)
});

export async function getRubric(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number
): Promise<VersionedRubric | null> {
	const {
		data,
		error: backendError,
		response
	} = await backendOperation(
		getCoursesCourseIdRubricsExerciseId({
			client: createBackendClient(ctx),
			path: { courseId, exerciseId }
		})
	);
	if (response.status === 404) return null;
	if (!data) throw backendResponseError(backendError, response);
	const rubric = validateBackendData(response, () => v.parse(rubricSchema, data));
	return { rubric, revision: requiredRevision(response) };
}

export type SaveRubricResult =
	| { ok: true; revision: number }
	| { ok: false; detail: string; failure: RequestFailure };

export type DeleteRubricResult =
	| { ok: true }
	| { ok: false; detail: string; failure: RequestFailure };

export async function saveRubric(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number,
	rubric: Rubric,
	expectedRevision: number | null
): Promise<SaveRubricResult> {
	const precondition =
		expectedRevision === null ? { 'If-None-Match': '*' } : { 'If-Match': `"${expectedRevision}"` };
	const { error: backendError, response } = await backendOperation(
		putCoursesCourseIdRubricsExerciseId({
			client: createBackendClient(ctx),
			path: { courseId, exerciseId },
			headers: precondition,
			body: rubric
		})
	);
	if (response.ok) return { ok: true, revision: requiredRevision(response) };
	const failure = backendFailure(backendError, response);
	return { ok: false, detail: failure.detail ?? failure.code, failure };
}

export async function deleteRubric(
	ctx: FetchContext,
	courseId: number,
	exerciseId: number,
	expectedRevision: number
): Promise<DeleteRubricResult> {
	const { error: backendError, response } = await backendOperation(
		deleteCoursesCourseIdRubricsExerciseId({
			client: createBackendClient(ctx),
			path: { courseId, exerciseId },
			headers: { 'If-Match': `"${expectedRevision}"` }
		})
	);
	if (response.ok) return { ok: true };
	const failure = backendFailure(backendError, response);
	return { ok: false, detail: failure.detail ?? failure.code, failure };
}

function requiredRevision(response: Response): number {
	return validateBackendData(response, () => {
		const revision = parseStrongRevisionEtag(response.headers.get('ETag'));
		if (revision === null) throw new TypeError('Rubric response has no strong revision');
		return revision;
	});
}

export async function listRubricExerciseCatalog(
	ctx: FetchContext,
	courseId: number,
	lang: string
): Promise<RubricExerciseOption[]> {
	const {
		data,
		error: backendError,
		response
	} = await backendOperation(
		getCoursesCourseIdRubricExercises({
			client: createBackendClient(ctx),
			path: { courseId },
			query: { lang }
		})
	);
	if (!data) throw backendResponseError(backendError, response);
	const { exercises } = validateBackendData(response, () =>
		v.parse(rubricExerciseCatalogSchema, data)
	);
	return exercises.map((exercise) => ({
		id: exercise.exerciseId,
		name: localizedName(exercise.name),
		weekName: localizedName(exercise.weekName),
		maxPoints: exercise.maxPoints,
		rubric: exercise.rubric
	}));
}
