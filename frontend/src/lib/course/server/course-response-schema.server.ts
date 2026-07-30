import * as v from 'valibot';
import {
	COURSE_CONFIGURATION_LIMITS,
	HIGHLIGHT_LANGUAGE_ID,
	LANGUAGE_SLUG,
	TAG_SLUG
} from '$lib/course/course-configuration-validation';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';

function hasUniqueValues<T>(values: readonly T[]): boolean {
	return new Set(values).size === values.length;
}

function uniqueArray<TSchema extends v.GenericSchema>(schema: TSchema, maxItems: number) {
	return v.pipe(
		v.array(schema),
		v.maxLength(maxItems),
		v.check(hasUniqueValues, 'Array items must be unique')
	);
}

const languageSchema = v.pipe(v.string(), v.regex(LANGUAGE_SLUG));
const tagSlugSchema = v.pipe(v.string(), v.regex(TAG_SLUG));

export const courseLanguagesSchema = v.pipe(
	uniqueArray(languageSchema, COURSE_CONFIGURATION_LIMITS.languages),
	v.minLength(1)
);

const configuredLanguagesSchema = uniqueArray(
	languageSchema,
	COURSE_CONFIGURATION_LIMITS.languages
);

export const highlightLanguagesSchema = uniqueArray(
	v.pipe(v.string(), v.regex(HIGHLIGHT_LANGUAGE_ID)),
	COURSE_CONFIGURATION_LIMITS.highlightLanguages
);

const courseTagSlugsSchema = uniqueArray(tagSlugSchema, COURSE_CONFIGURATION_LIMITS.tags);

const courseTagSchema = v.object({
	slug: tagSlugSchema,
	name: v.pipe(v.string(), v.nonEmpty(), v.maxLength(COURSE_CONFIGURATION_LIMITS.tagNameChars)),
	description: v.pipe(v.string(), v.maxLength(COURSE_CONFIGURATION_LIMITS.tagDescriptionChars)),
	color: v.pipe(v.string(), v.maxLength(COURSE_CONFIGURATION_LIMITS.tagColorChars)),
	fontWhite: v.boolean()
});

export const courseTagsSchema = v.pipe(
	v.array(courseTagSchema),
	v.maxLength(COURSE_CONFIGURATION_LIMITS.tags),
	v.check(
		(tags) => hasUniqueValues(tags.map(({ slug }) => slug)),
		'Course tag slugs must be unique'
	)
);

export const configuredGraderSchema = v.object({
	userId: positiveSafeIntegerSchema,
	username: v.pipe(
		v.string(),
		v.nonEmpty(),
		v.maxLength(COURSE_CONFIGURATION_LIMITS.graderUsernameChars)
	),
	fullName: v.nullable(
		v.pipe(v.string(), v.maxLength(COURSE_CONFIGURATION_LIMITS.graderFullNameChars))
	),
	role: v.picklist(['ASSISTANT', 'TEACHER']),
	languages: configuredLanguagesSchema,
	feedbackTags: courseTagSlugsSchema,
	gradingTags: courseTagSlugsSchema
});

export const configuredGradersSchema = v.pipe(
	v.array(configuredGraderSchema),
	v.maxLength(COURSE_CONFIGURATION_LIMITS.graders),
	v.check(
		(graders) => hasUniqueValues(graders.map(({ userId }) => userId)),
		'Configured grader user IDs must be unique'
	)
);
