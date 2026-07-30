import type { Course } from '../model/course';
import type { FetchContext } from '$lib/server/backend';
import { getCourseStaff } from './courses.server';
import { getCourseDraftContext, getCourseSettings } from './course-settings.server';
import { highlightLanguageOptions } from './highlight-language-options.server';

export async function loadCourseSettingsPage(ctx: FetchContext, course: Course) {
	const [settings, staff, draftContext] = await Promise.all([
		getCourseSettings(ctx, course.id),
		getCourseStaff(ctx, course.id),
		getCourseDraftContext(ctx, course.id)
	]);
	return { course, settings, staff, draftContext, highlightLanguageOptions };
}
