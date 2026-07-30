import * as v from 'valibot';
import { command, query, requested } from '$app/server';
import { absoluteHttpUrlSchema, positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import {
	COURSE_CONFIGURATION_LIMITS,
	COURSE_SLUG,
	HIGHLIGHT_LANGUAGE_ID,
	LANGUAGE_SLUG,
	TAG_SLUG
} from '$lib/course/course-configuration-validation';
import { getCourseSettings } from './course-settings.remote';
import { courseSettingsService } from './server/course-settings-service.server';

const languageSlug = v.pipe(v.string(), v.regex(LANGUAGE_SLUG));
const highlightLanguageId = v.pipe(v.string(), v.regex(HIGHLIGHT_LANGUAGE_ID));
const courseSlug = v.pipe(v.string(), v.regex(COURSE_SLUG));
const tagSlug = v.pipe(v.string(), v.regex(TAG_SLUG));

const graderSchema = v.object({
	userId: positiveSafeIntegerSchema,
	languages: v.pipe(v.array(languageSlug), v.maxLength(COURSE_CONFIGURATION_LIMITS.languages)),
	feedbackTags: v.pipe(v.array(tagSlug), v.maxLength(COURSE_CONFIGURATION_LIMITS.tags)),
	gradingTags: v.pipe(v.array(tagSlug), v.maxLength(COURSE_CONFIGURATION_LIMITS.tags))
});

export const getCourseDraftContext = query(
	v.object({ courseId: positiveSafeIntegerSchema }),
	(input) => courseSettingsService.draftContext(input)
);

export const createCourseConfiguration = command(
	v.object({
		courseId: positiveSafeIntegerSchema,
		copyFromCourseId: v.nullable(positiveSafeIntegerSchema),
		slug: courseSlug,
		name: v.pipe(v.string(), v.minLength(1), v.maxLength(COURSE_CONFIGURATION_LIMITS.nameChars)),
		languages: v.pipe(
			v.array(languageSlug),
			v.minLength(1),
			v.maxLength(COURSE_CONFIGURATION_LIMITS.languages)
		),
		highlightLanguages: v.pipe(
			v.array(highlightLanguageId),
			v.maxLength(COURSE_CONFIGURATION_LIMITS.highlightLanguages)
		),
		listed: v.boolean(),
		courseConfigUrl: v.nullable(
			v.pipe(absoluteHttpUrlSchema, v.maxLength(COURSE_CONFIGURATION_LIMITS.urlChars))
		),
		visibleTagSlugs: v.pipe(v.array(tagSlug), v.maxLength(COURSE_CONFIGURATION_LIMITS.tags)),
		graders: v.pipe(v.array(graderSchema), v.maxLength(COURSE_CONFIGURATION_LIMITS.graders))
	}),
	async (body) => {
		const result = await courseSettingsService.create(body);
		if (result.ok) {
			await Promise.all([
				requested(getCourseSettings, 4).refreshAll(),
				requested(getCourseDraftContext, 4).refreshAll()
			]);
		}
		return result;
	}
);
