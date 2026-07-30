import * as v from 'valibot';
import { command } from '$app/server';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { courseSettingsService } from './server/course-settings-service.server';

export const deleteCourseConfiguration = command(
	v.object({ courseId: positiveSafeIntegerSchema, revision: positiveSafeIntegerSchema }),
	(input) => courseSettingsService.delete(input)
);
