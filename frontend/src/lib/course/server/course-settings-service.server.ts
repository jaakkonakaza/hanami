import { requestContext } from '$lib/server/backend';
import type { VersionedCourseConfiguration } from '../course-configuration-models';
import * as api from './course-settings.server';

export const courseSettingsService = {
	save(input: { courseId: number; settings: VersionedCourseConfiguration }) {
		return api.saveCourseSettings(requestContext(), input.courseId, input.settings);
	},
	refreshTags(input: { courseId: number; revision: number }) {
		return api.refreshCourseTags(requestContext(), input.courseId, input.revision);
	},
	importGraders(input: { courseId: number; revision: number; csv: string }) {
		return api.importGradersCsv(requestContext(), input.courseId, input.revision, input.csv);
	},
	gradersCsv(input: { courseId: number }) {
		return api.getGradersCsv(requestContext(), input.courseId);
	},
	settings(input: { courseId: number }) {
		return api.getCourseSettings(requestContext(), input.courseId);
	},
	draftContext(input: { courseId: number }) {
		return api.getCourseDraftContext(requestContext(), input.courseId);
	},
	resolveGrader(input: { courseId: number; email: string }) {
		return api.resolveGraderProfile(requestContext(), input.courseId, input.email);
	},
	graderProfiles(input: { courseId: number; userIds: number[] }) {
		return api.getGraderProfiles(requestContext(), input.courseId, input.userIds);
	},
	create(input: api.CourseConfigurationCreateInput) {
		return api.createCourseConfiguration(requestContext(), input);
	},
	refreshTemplates(input: { courseId: number }) {
		return api.refreshCourseTemplates(requestContext(), input.courseId);
	},
	delete(input: { courseId: number; revision: number }) {
		return api.deleteCourseSettings(requestContext(), input.courseId, input.revision);
	}
};
