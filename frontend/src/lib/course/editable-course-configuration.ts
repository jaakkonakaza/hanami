import type { VersionedCourseConfiguration } from './course-configuration-models';

export const EDITABLE_COURSE_CONFIGURATION_KEYS = [
	'name',
	'languages',
	'highlightLanguages',
	'courseConfigUrl',
	'templates',
	'visibleTagSlugs',
	'listed'
] as const satisfies readonly (keyof VersionedCourseConfiguration)[];

type EditableCourseConfigurationKey = (typeof EDITABLE_COURSE_CONFIGURATION_KEYS)[number];

export type EditableCourseConfiguration = Pick<
	VersionedCourseConfiguration,
	EditableCourseConfigurationKey
>;

export function editableCourseConfiguration(
	settings: Pick<VersionedCourseConfiguration, EditableCourseConfigurationKey>
): EditableCourseConfiguration {
	return Object.fromEntries(
		EDITABLE_COURSE_CONFIGURATION_KEYS.map((key) => [key, settings[key]])
	) as EditableCourseConfiguration;
}

export function formatEditableCourseConfigurationJson(
	settings: Pick<VersionedCourseConfiguration, EditableCourseConfigurationKey>
): string {
	return `${JSON.stringify(editableCourseConfiguration(settings), null, 2)}\n`;
}
