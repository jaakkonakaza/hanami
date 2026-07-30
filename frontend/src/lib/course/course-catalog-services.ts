import { createCourseConfiguration, getCourseDraftContext } from './course-draft.remote';
import { getGraderProfile, getGradersCsv, resolveGraderProfile } from './course-graders.remote';
import { getCourseSettings } from './course-settings.remote';
import type { NewCourseDraftServices } from './model/new-course-draft-state.svelte';

export const newCourseDraftServices: NewCourseDraftServices = {
	getDraftContext: (input) => getCourseDraftContext(input),
	getSettings: (input) => getCourseSettings(input),
	getGradersCsv: (input) => getGradersCsv(input),
	getProfiles: async ({ courseId, userIds }) =>
		(await Promise.all(userIds.map((userId) => getGraderProfile({ courseId, userId })))).filter(
			(profile) => profile !== null
		),
	resolveProfile: (input) => resolveGraderProfile(input),
	createConfiguration: (input) =>
		createCourseConfiguration(input).updates(
			getCourseSettings({ courseId: input.courseId }),
			getCourseDraftContext({ courseId: input.courseId })
		)
};
