import * as v from 'valibot';
import { command } from '$app/server';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { courseSettingsService } from './server/course-settings-service.server';

export const refreshCourseTemplates = command(
	v.object({ courseId: positiveSafeIntegerSchema }),
	async (input) => {
		return await courseSettingsService.refreshTemplates(input);
	}
);
