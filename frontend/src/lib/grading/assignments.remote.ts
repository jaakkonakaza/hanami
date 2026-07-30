import * as v from 'valibot';
import { command, requested } from '$app/server';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { assignmentService } from '$lib/grading/server/assignment-service.server';
import { loadGradingQueue } from './grading.remote';

export const saveAssignments = command(
	v.object({
		courseId: positiveSafeIntegerSchema,
		exerciseId: positiveSafeIntegerSchema,
		changes: v.array(
			v.object({
				studentId: positiveSafeIntegerSchema,
				assigneeUserId: v.nullable(positiveSafeIntegerSchema)
			})
		)
	}),
	async (input) => {
		const result = await assignmentService.save(input);
		if (result.success) await requested(loadGradingQueue, 4).refreshAll();
		return result;
	}
);

export const autoAssignExercise = command(
	v.object({
		courseId: positiveSafeIntegerSchema,
		exerciseId: positiveSafeIntegerSchema,
		replaceExisting: v.boolean()
	}),
	async (input) => {
		const result = await assignmentService.autoAssign(input);
		if (result.success) await requested(loadGradingQueue, 4).refreshAll();
		return result;
	}
);
