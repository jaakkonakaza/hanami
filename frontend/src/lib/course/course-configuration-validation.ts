import type {
	CourseGrader,
	GraderTagVisibilityUpdate,
	SuspendedGraderTagClaims
} from './course-configuration-models';

export const LANGUAGE_SLUG = /^[a-z]{2,20}$/;
export const HIGHLIGHT_LANGUAGE_ID = /^[a-z0-9][a-z0-9-]{0,49}$/;
export const COURSE_SLUG = /^[a-z][a-z0-9-]{0,99}$/;
export const TAG_SLUG = /^[a-z0-9][a-z0-9-]{0,49}$/;
export const COURSE_CONFIGURATION_LIMITS = {
	nameChars: 100,
	urlChars: 2_048,
	encodedBytes: 1_750_000,
	languages: 20,
	highlightLanguages: 256,
	tags: 256,
	graders: 256,
	manualGradingExercises: 2_048,
	tagNameChars: 255,
	tagDescriptionChars: 2_000,
	tagColorChars: 64,
	graderUsernameChars: 255,
	graderFullNameChars: 512,
	graderEmailChars: 320
} as const;
const TEMPLATE_EXTENSION = /^[a-z0-9][a-z0-9+#_-]{0,15}$/;
const RESERVED_COURSE_SLUGS = new Set([
	'api',
	'auth',
	'courses',
	'preview',
	'privacy',
	'settings',
	'signin',
	'lti'
]);

export type CourseSlugValidation = 'required' | 'format' | 'reserved' | null;

export function validateCourseSlug(raw: string): CourseSlugValidation {
	const slug = raw.trim();
	if (!slug) return 'required';
	if (!COURSE_SLUG.test(slug)) return 'format';
	return RESERVED_COURSE_SLUGS.has(slug) ? 'reserved' : null;
}

export function isLanguageSlug(value: string): boolean {
	return LANGUAGE_SLUG.test(value);
}

export function isValidTemplateExtension(value: string): boolean {
	return TEMPLATE_EXTENSION.test(value);
}

export function normalizeTemplateExtension(value: string): string {
	return value.trim().replace(/^\./, '').toLowerCase();
}

export function parseTemplateExtensionsInput(value: string): string[] {
	return [...new Set(value.split(/[\s,]/).map(normalizeTemplateExtension).filter(Boolean))];
}

export function normalizeExcludedPathSegments(values: string[]): string[] {
	return [...new Set(values.map((value) => value.trim().toLowerCase()).filter(Boolean))];
}

export function parseExcludedPathSegmentsInput(value: string): string[] {
	return normalizeExcludedPathSegments(value.split(','));
}

export function isValidExcludedPathSegment(value: string): boolean {
	return (
		value.length > 0 &&
		value.length <= 64 &&
		value !== '.' &&
		value !== '..' &&
		!value.includes('/') &&
		!value.includes('\\')
	);
}

export function isValidHttpUrl(raw: string): boolean {
	const value = raw.trim();
	if (!value) return true;
	try {
		const url = new URL(value);
		return (url.protocol === 'http:' || url.protocol === 'https:') && Boolean(url.hostname);
	} catch {
		return false;
	}
}

export function prioritizeCourseLanguage(languages: string[], language: string): string[] {
	return languages.includes(language)
		? [language, ...languages.filter((candidate) => candidate !== language)]
		: languages;
}

export function countRemovedGraderTagClaims(
	graders: CourseGrader[],
	currentVisibleTags: string[],
	nextVisibleTags: string[]
): number {
	const removedTags = new Set(currentVisibleTags.filter((tag) => !nextVisibleTags.includes(tag)));
	return graders.reduce((count, grader) => {
		const claims = [...grader.feedbackTags, ...grader.gradingTags];
		return count + claims.filter((tag) => removedTags.has(tag)).length;
	}, 0);
}

export function reconcileGraderTagVisibility(
	graders: CourseGrader[],
	currentVisibleTags: string[],
	nextVisibleTags: string[],
	suspendedClaims: SuspendedGraderTagClaims
): GraderTagVisibilityUpdate {
	const removedTags = currentVisibleTags.filter((tag) => !nextVisibleTags.includes(tag));
	const restoredTags = nextVisibleTags.filter((tag) => !currentVisibleTags.includes(tag));
	const nextClaims = Object.fromEntries(
		Object.entries(suspendedClaims).map(([tag, positions]) => [tag, { ...positions }])
	);

	let nextGraders = graders.map((grader) => ({
		...grader,
		feedbackTags: [...grader.feedbackTags],
		gradingTags: [...grader.gradingTags]
	}));
	for (const field of ['feedbackTags', 'gradingTags'] as const) {
		for (const tag of removedTags) {
			const claimKey = `${field}:${tag}`;
			const affected = Object.fromEntries(
				nextGraders.flatMap((grader) => {
					const position = grader[field].indexOf(tag);
					return position >= 0 ? [[grader.userId, position]] : [];
				})
			);
			if (Object.keys(affected).length > 0) {
				nextClaims[claimKey] = { ...nextClaims[claimKey], ...affected };
				nextGraders = nextGraders.map((grader) => ({
					...grader,
					[field]: grader[field].filter((candidate) => candidate !== tag)
				}));
			}
		}

		for (const tag of restoredTags) {
			const claimKey = `${field}:${tag}`;
			const affected = nextClaims[claimKey] ?? {};
			nextGraders = nextGraders.map((grader) => {
				const position = affected[grader.userId];
				if (position === undefined || grader[field].includes(tag)) return grader;
				const tags = [...grader[field]];
				tags.splice(Math.min(position, tags.length), 0, tag);
				return { ...grader, [field]: tags };
			});
			delete nextClaims[claimKey];
		}
	}

	return { graders: nextGraders, suspendedClaims: nextClaims };
}
