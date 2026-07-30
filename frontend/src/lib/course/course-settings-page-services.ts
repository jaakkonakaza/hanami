import type { VersionedCourseConfiguration } from './course-configuration-models';
import { deleteCourseConfiguration } from './course-deletion.remote';
import { getCourseDraftContext } from './course-draft.remote';
import { getGradersCsv, importGradersCsv, resolveGraderProfile } from './course-graders.remote';
import {
	getCourseSettings,
	replaceCourseSettings,
	saveCourseSettings
} from './course-settings.remote';
import { refreshCourseTags } from './course-tags.remote';
import { refreshCourseTemplates } from './course-templates.remote';

export const courseSettingsPageServices = {
	delete(courseId: number, revision: number) {
		return deleteCourseConfiguration({ courseId, revision });
	},
	async save(settings: VersionedCourseConfiguration) {
		return await saveCourseSettings({
			courseId: settings.id,
			source: JSON.stringify(settings)
		}).updates(
			getCourseSettings({ courseId: settings.id }),
			getCourseDraftContext({ courseId: settings.id })
		);
	},
	async replace(settings: VersionedCourseConfiguration) {
		return await replaceCourseSettings({
			courseId: settings.id,
			revision: settings.revision,
			source: JSON.stringify(settings)
		}).updates(
			getCourseSettings({ courseId: settings.id }),
			getCourseDraftContext({ courseId: settings.id })
		);
	},
	async refreshTags(courseId: number, revision: number) {
		return await refreshCourseTags({ courseId, revision });
	},
	async refreshTemplates(courseId: number) {
		return await refreshCourseTemplates({ courseId });
	},
	resolveGrader(courseId: number, email: string) {
		return resolveGraderProfile({ courseId, email });
	},
	gradersCsv(courseId: number) {
		return getGradersCsv({ courseId });
	},
	async importGraders(courseId: number, revision: number, csv: string) {
		return await importGradersCsv({ courseId, revision, csv }).updates(
			getCourseSettings({ courseId }),
			getCourseDraftContext({ courseId })
		);
	}
};
