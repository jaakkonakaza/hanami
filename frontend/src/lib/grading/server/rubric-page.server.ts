import type { Course } from '$lib/course/model/course';
import { courseLang } from '$lib/course/course.server';
import type { FetchContext } from '$lib/server/backend';
import { getRubric, listRubricExerciseCatalog } from './rubric-api.server';

export async function loadRubricListPage(ctx: FetchContext, course: Course) {
	const catalog = await listRubricExerciseCatalog(ctx, course.id, courseLang(course));
	return {
		course,
		rubrics: catalog.flatMap((exercise) => (exercise.rubric === null ? [] : [exercise.rubric])),
		exercises: catalog.map(({ rubric: _rubric, ...exercise }) => exercise)
	};
}

export async function loadRubricEditorPage(ctx: FetchContext, course: Course, exerciseId: number) {
	const [rubric, exercises] = await Promise.all([
		getRubric(ctx, course.id, exerciseId),
		listRubricExerciseCatalog(ctx, course.id, courseLang(course))
	]);
	return {
		course,
		exerciseId,
		rubric,
		exercise: exercises.find((exercise) => exercise.id === exerciseId) ?? null,
		exercises
	};
}
