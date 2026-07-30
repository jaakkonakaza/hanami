import type { VersionedCourseConfiguration } from './course-configuration-models';

export const grader = (
	userId: number,
	languages: string[],
	feedbackTags: string[] = [],
	gradingTags: string[] = []
) => ({ userId, languages, feedbackTags, gradingTags });
export const configuration = (
	overrides: Partial<VersionedCourseConfiguration> = {}
): VersionedCourseConfiguration => ({
	revision: 1,
	schemaVersion: 1,
	id: 7,
	slug: 'o1',
	name: 'O1',
	languages: ['en'],
	highlightLanguages: ['python'],
	courseConfigUrl: null,
	templates: { automaticExtensions: true, extensions: [], excludedPathSegments: ['lib'] },
	ltiLoginUrl: 'https://plus.example.test/lti',
	listed: true,
	tags: [],
	visibleTagSlugs: [],
	graders: [],
	manualGradingExercises: [],
	...overrides
});
