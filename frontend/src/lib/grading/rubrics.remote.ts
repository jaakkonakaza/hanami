import { command } from '$app/server';
import * as v from 'valibot';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { rubricSchema } from './rubric-schema';
import { rubricService } from './server/rubric-service.server';

export const saveRubric = command(
	v.object({
		courseId: positiveSafeIntegerSchema,
		exerciseId: positiveSafeIntegerSchema,
		rubric: rubricSchema,
		revision: v.nullable(positiveSafeIntegerSchema)
	}),
	(input) => rubricService.save(input)
);

export const deleteRubric = command(
	v.object({
		courseId: positiveSafeIntegerSchema,
		exerciseId: positiveSafeIntegerSchema,
		revision: positiveSafeIntegerSchema
	}),
	(input) => rubricService.delete(input)
);

export const duplicateRubric = command(
	v.object({
		courseId: positiveSafeIntegerSchema,
		fromExerciseId: positiveSafeIntegerSchema,
		toExerciseId: positiveSafeIntegerSchema
	}),
	(input) => rubricService.duplicate(input)
);
