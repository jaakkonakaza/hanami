import type { Course } from '$lib/course/model/course';
import { courseLang, getCourseStaff } from '$lib/course/course.server';
import type { FetchContext } from '$lib/server/backend';
import { getGradingQueue } from './grading-api.server';
import { listRubricExerciseCatalog } from './rubric-api.server';

export type GradingSubmissionsPageDependencies = {
	loadCatalog: typeof listRubricExerciseCatalog;
	loadStaff: typeof getCourseStaff;
	loadQueue: typeof getGradingQueue;
};

export class GradingSubmissionsPageService {
	constructor(private readonly dependencies: GradingSubmissionsPageDependencies) {}

	start(ctx: FetchContext, course: Course, requestedExerciseId: number | null) {
		const lang = courseLang(course);
		const resolvedShell = this.dependencies.loadCatalog(ctx, course.id, lang).then((catalog) => {
			const requestedExercise = catalog.find((exercise) => exercise.id === requestedExerciseId);
			const selectedExercise =
				requestedExercise ?? catalog.find((exercise) => exercise.rubric !== null) ?? null;
			return {
				exerciseOptions: catalog.map((exercise) => ({
					exerciseId: exercise.id,
					title: exercise.name[lang] ?? exercise.name.en ?? `#${exercise.id}`
				})),
				exerciseId: selectedExercise?.id ?? null,
				rubricMaxPoints: selectedExercise?.rubric?.maxTotal ?? null
			};
		});
		const staff = this.dependencies.loadStaff(ctx, course.id);
		const page = Promise.all([resolvedShell, staff]).then(async ([resolved, resolvedStaff]) => {
			const queue =
				resolved.exerciseId === null
					? null
					: await this.dependencies.loadQueue(ctx, course.id, resolved.exerciseId, {});
			return {
				course,
				lang,
				exerciseOptions: resolved.exerciseOptions,
				staff: resolvedStaff,
				exerciseId: resolved.exerciseId,
				rubricMaxPoints: resolved.rubricMaxPoints,
				queue
			};
		});

		return { page };
	}
}

const gradingSubmissionsPageService = new GradingSubmissionsPageService({
	loadCatalog: listRubricExerciseCatalog,
	loadStaff: getCourseStaff,
	loadQueue: getGradingQueue
});

export function startGradingSubmissionsPage(
	ctx: FetchContext,
	course: Course,
	requestedExerciseId: number | null
) {
	return gradingSubmissionsPageService.start(ctx, course, requestedExerciseId);
}
