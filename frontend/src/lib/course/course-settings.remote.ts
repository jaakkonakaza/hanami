import * as v from 'valibot';
import { command, query, requested } from '$app/server';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import {
	parseCourseConfigurationJson,
	withCurrentRevision
} from '$lib/course/course-configuration-json';
import { courseSettingsService } from './server/course-settings-service.server';

const courseRef = v.object({ courseId: positiveSafeIntegerSchema });

export const getCourseSettings = query(courseRef, (input) => courseSettingsService.settings(input));

export const replaceCourseSettings = command(
	v.object({
		courseId: positiveSafeIntegerSchema,
		revision: positiveSafeIntegerSchema,
		source: v.string()
	}),
	async ({ courseId, revision, source }) => {
		const result = await courseSettingsService.save({
			courseId,
			settings: withCurrentRevision(parseCourseConfigurationJson(source), revision)
		});
		if (result.ok) await requested(getCourseSettings, 4).refreshAll();
		return result;
	}
);

export const saveCourseSettings = command(
	v.object({ courseId: positiveSafeIntegerSchema, source: v.string() }),
	async ({ courseId, source }) => {
		const result = await courseSettingsService.save({
			courseId,
			settings: parseCourseConfigurationJson(source)
		});
		if (result.ok) await requested(getCourseSettings, 4).refreshAll();
		return result;
	}
);
