import * as v from 'valibot';
import { command, query, requested } from '$app/server';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { COURSE_CONFIGURATION_LIMITS } from './course-configuration-validation';
import { loadGraderProfileBatch } from './grader-profile-batch';
import { getCourseSettings } from './course-settings.remote';
import { courseSettingsService } from './server/course-settings-service.server';

const courseRef = v.object({ courseId: positiveSafeIntegerSchema });

export const getGradersCsv = query(courseRef, (input) => courseSettingsService.gradersCsv(input));

export const resolveGraderProfile = query(
	v.object({
		courseId: positiveSafeIntegerSchema,
		email: v.pipe(v.string(), v.email(), v.maxLength(COURSE_CONFIGURATION_LIMITS.graderEmailChars))
	}),
	(input) => courseSettingsService.resolveGrader(input)
);

export const getGraderProfile = query.batch(
	v.object({ courseId: positiveSafeIntegerSchema, userId: positiveSafeIntegerSchema }),
	(inputs) =>
		loadGraderProfileBatch(inputs, (courseId, userIds) =>
			courseSettingsService.graderProfiles({ courseId, userIds })
		)
);

export const importGradersCsv = command(
	v.object({
		courseId: positiveSafeIntegerSchema,
		revision: positiveSafeIntegerSchema,
		csv: v.string()
	}),
	async (input) => {
		const result = await courseSettingsService.importGraders(input);
		if (result.ok) await requested(getCourseSettings, 4).refreshAll();
		return result;
	}
);
