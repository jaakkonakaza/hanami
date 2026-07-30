import type { CourseGrader } from '$lib/course/course-configuration-models';
import { isValidHttpUrl, validateCourseSlug } from '$lib/course/course-configuration-validation';

export function reconcileCopiedCourseSettings(
	settings: { visibleTagSlugs: string[]; graders: CourseGrader[] },
	knownTagSlugs: ReadonlySet<string>,
	targetStaffIds: ReadonlySet<number>
): {
	visibleTagSlugs: string[];
	graders: CourseGrader[];
	skippedTagCount: number;
	skippedGraderCount: number;
} {
	const visibleTagSlugs = settings.visibleTagSlugs.filter((tag) => knownTagSlugs.has(tag));
	const visibleTags = new Set(visibleTagSlugs);
	const graders = settings.graders
		.filter((grader) => targetStaffIds.has(grader.userId))
		.map((grader) => ({
			userId: grader.userId,
			languages: [...grader.languages],
			feedbackTags: grader.feedbackTags.filter((tag) => visibleTags.has(tag)),
			gradingTags: grader.gradingTags.filter((tag) => visibleTags.has(tag))
		}));
	return {
		visibleTagSlugs,
		graders,
		skippedTagCount: settings.visibleTagSlugs.length - visibleTagSlugs.length,
		skippedGraderCount: settings.graders.length - graders.length
	};
}

export type NewCourseDraftPayload = {
	courseId: number;
	copyFromCourseId: number | null;
	slug: string;
	name: string;
	languages: string[];
	highlightLanguages: string[];
	listed: boolean;
	courseConfigUrl: string | null;
	visibleTagSlugs: string[];
	graders: CourseGrader[];
};

export function buildNewCourseDraftPayload(input: {
	courseId: number;
	copyFromCourseId: number | null;
	slug: string;
	name: string;
	languages: string[];
	highlightLanguages: string[];
	listed: boolean;
	courseConfigUrl: string;
	visibleTagSlugs: string[];
	availableTagSlugs: readonly string[];
	graders: CourseGrader[];
}): NewCourseDraftPayload | null {
	const availableTags = new Set(input.availableTagSlugs);
	const visibleTags = new Set(input.visibleTagSlugs);
	const tagsValid =
		visibleTags.size === input.visibleTagSlugs.length &&
		input.visibleTagSlugs.every((tag) => availableTags.has(tag)) &&
		input.graders.every(
			(grader) =>
				new Set(grader.feedbackTags).size === grader.feedbackTags.length &&
				new Set(grader.gradingTags).size === grader.gradingTags.length &&
				[...grader.feedbackTags, ...grader.gradingTags].every((tag) => visibleTags.has(tag))
		);
	if (
		validateCourseSlug(input.slug) !== null ||
		!input.name.trim() ||
		input.languages.length === 0 ||
		!isValidHttpUrl(input.courseConfigUrl) ||
		!tagsValid
	) {
		return null;
	}
	return {
		courseId: input.courseId,
		copyFromCourseId: input.copyFromCourseId,
		slug: input.slug.trim(),
		name: input.name.trim(),
		languages: [...input.languages],
		highlightLanguages: [...input.highlightLanguages],
		listed: input.listed,
		courseConfigUrl: input.courseConfigUrl.trim() || null,
		visibleTagSlugs: [...input.visibleTagSlugs],
		graders: input.graders.map((grader) => ({
			userId: grader.userId,
			languages: [...grader.languages],
			feedbackTags: [...grader.feedbackTags],
			gradingTags: [...grader.gradingTags]
		}))
	};
}
