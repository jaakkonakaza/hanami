import { requestContext } from '$lib/server/backend';
import { deleteRubric, getRubric, saveRubric } from './rubric-api.server';
import type { Rubric } from '../rubric-model';

export const rubricService = {
	save(input: { courseId: number; exerciseId: number; rubric: Rubric; revision: number | null }) {
		return saveRubric(
			requestContext(),
			input.courseId,
			input.exerciseId,
			input.rubric,
			input.revision
		);
	},
	delete(input: { courseId: number; exerciseId: number; revision: number }) {
		return deleteRubric(requestContext(), input.courseId, input.exerciseId, input.revision);
	},
	async duplicate(input: { courseId: number; fromExerciseId: number; toExerciseId: number }) {
		const ctx = requestContext();
		const source = await getRubric(ctx, input.courseId, input.fromExerciseId);
		if (source === null) return { ok: false as const, detail: 'not_found' };
		return await saveRubric(ctx, input.courseId, input.toExerciseId, source.rubric, null);
	}
};
