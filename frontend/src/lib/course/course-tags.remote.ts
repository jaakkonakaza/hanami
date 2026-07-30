import * as v from 'valibot';
import { command } from '$app/server';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { courseSettingsService } from './server/course-settings-service.server';

export const refreshCourseTags = command(
	v.object({ courseId: positiveSafeIntegerSchema, revision: positiveSafeIntegerSchema }),
	async (input) => {
		return await courseSettingsService.refreshTags(input);
	}
);
