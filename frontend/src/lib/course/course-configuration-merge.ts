import type { CourseGrader, VersionedCourseConfiguration } from './course-configuration-models';

export function mergeConcurrentCourseConfiguration(
	saved: VersionedCourseConfiguration,
	draftAtSaveStart: VersionedCourseConfiguration,
	current: VersionedCourseConfiguration
): VersionedCourseConfiguration {
	const changed = (before: unknown, after: unknown) =>
		JSON.stringify(before) !== JSON.stringify(after);
	const concurrent = <T>(serverValue: T, before: T, after: T): T =>
		structuredClone(changed(before, after) ? after : serverValue);

	const languages = concurrent(saved.languages, draftAtSaveStart.languages, current.languages);
	const highlightLanguages = concurrent(
		saved.highlightLanguages,
		draftAtSaveStart.highlightLanguages,
		current.highlightLanguages
	);
	const knownTagSlugs = new Set(saved.tags.map((tag) => tag.slug));
	const visibleTagSlugs = concurrent(
		saved.visibleTagSlugs,
		draftAtSaveStart.visibleTagSlugs,
		current.visibleTagSlugs
	).filter((slug) => knownTagSlugs.has(slug));
	const visibleTags = new Set(visibleTagSlugs);
	const availableLanguages = new Set(languages);
	const beforeGraders = new Map(draftAtSaveStart.graders.map((grader) => [grader.userId, grader]));
	const currentGraders = new Map(current.graders.map((grader) => [grader.userId, grader]));
	const savedGraders = new Map(saved.graders.map((grader) => [grader.userId, grader]));
	const graders: CourseGrader[] = [];

	for (const savedGrader of saved.graders) {
		const before = beforeGraders.get(savedGrader.userId);
		const after = currentGraders.get(savedGrader.userId);
		if (before && !after) continue;
		if (!before || !after) {
			graders.push(structuredClone(savedGrader));
			continue;
		}
		graders.push({
			userId: savedGrader.userId,
			languages: concurrent(savedGrader.languages, before.languages, after.languages).filter(
				(language) => availableLanguages.has(language)
			),
			feedbackTags: concurrent(
				savedGrader.feedbackTags,
				before.feedbackTags,
				after.feedbackTags
			).filter((tag) => visibleTags.has(tag)),
			gradingTags: concurrent(
				savedGrader.gradingTags,
				before.gradingTags,
				after.gradingTags
			).filter((tag) => visibleTags.has(tag))
		});
	}
	for (const grader of current.graders) {
		if (beforeGraders.has(grader.userId) || savedGraders.has(grader.userId)) continue;
		graders.push({
			userId: grader.userId,
			languages: grader.languages.filter((language) => availableLanguages.has(language)),
			feedbackTags: grader.feedbackTags.filter((tag) => visibleTags.has(tag)),
			gradingTags: grader.gradingTags.filter((tag) => visibleTags.has(tag))
		});
	}

	return {
		...structuredClone(saved),
		name: concurrent(saved.name, draftAtSaveStart.name, current.name),
		languages,
		highlightLanguages,
		courseConfigUrl: concurrent(
			saved.courseConfigUrl,
			draftAtSaveStart.courseConfigUrl,
			current.courseConfigUrl
		),
		templates: concurrent(saved.templates, draftAtSaveStart.templates, current.templates),
		listed: concurrent(saved.listed, draftAtSaveStart.listed, current.listed),
		visibleTagSlugs,
		graders,
		manualGradingExercises: concurrent(
			saved.manualGradingExercises,
			draftAtSaveStart.manualGradingExercises,
			current.manualGradingExercises
		)
	};
}
