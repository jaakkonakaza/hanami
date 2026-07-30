import type { AplusUserTag } from '$lib/aplus/user-tags';
import {
	COURSE_CONFIGURATION_SCHEMA_VERSION,
	type CourseGrader,
	type CourseTemplateSettings,
	type VersionedCourseConfiguration
} from './course-configuration-models';
import {
	COURSE_CONFIGURATION_LIMITS,
	COURSE_SLUG,
	HIGHLIGHT_LANGUAGE_ID,
	LANGUAGE_SLUG,
	TAG_SLUG,
	isValidExcludedPathSegment,
	isValidTemplateExtension,
	normalizeExcludedPathSegments,
	normalizeTemplateExtension
} from './course-configuration-validation';
import { absoluteHttpUrlSchema } from '$lib/http/runtime-schema';
import * as v from 'valibot';

const COURSE_CONFIGURATION_KEYS = new Set([
	'revision',
	'schemaVersion',
	'id',
	'slug',
	'name',
	'languages',
	'highlightLanguages',
	'courseConfigUrl',
	'templates',
	'ltiLoginUrl',
	'listed',
	'tags',
	'visibleTagSlugs',
	'graders',
	'manualGradingExercises'
]);

export function withCurrentRevision(
	document: VersionedCourseConfiguration,
	revision: number
): VersionedCourseConfiguration {
	return { ...document, revision };
}

export function parseCourseConfigurationJson(source: string): VersionedCourseConfiguration {
	return parseCourseConfiguration(JSON.parse(source) as unknown);
}

export function parseCourseConfiguration(value: unknown): VersionedCourseConfiguration {
	const parsed = record(value, 'Configuration');
	const unknownKeys = Object.keys(parsed).filter((key) => !COURSE_CONFIGURATION_KEYS.has(key));
	if (unknownKeys.length > 0) throw new Error(`Unknown field: ${unknownKeys[0]}`);

	const revision = positiveInteger(parsed.revision, 'revision');
	const schemaVersion = positiveInteger(parsed.schemaVersion, 'schemaVersion');
	if (schemaVersion !== COURSE_CONFIGURATION_SCHEMA_VERSION) {
		throw new Error('Unsupported schemaVersion');
	}
	const id = positiveInteger(parsed.id, 'id');
	const slug = matchingString(parsed.slug, COURSE_SLUG, 'slug');
	const name = nonEmptyString(parsed.name, 'name', COURSE_CONFIGURATION_LIMITS.nameChars);
	const languages = uniqueStringArray(
		parsed.languages,
		LANGUAGE_SLUG,
		'languages',
		true,
		COURSE_CONFIGURATION_LIMITS.languages
	);
	const highlightLanguages = uniqueStringArray(
		parsed.highlightLanguages,
		HIGHLIGHT_LANGUAGE_ID,
		'highlightLanguages',
		false,
		COURSE_CONFIGURATION_LIMITS.highlightLanguages
	);
	const courseConfigUrl = nullableHttpUrl(parsed.courseConfigUrl, 'courseConfigUrl');
	const templates = parseTemplateSettings(parsed.templates);
	const ltiLoginUrl = nullableHttpUrl(parsed.ltiLoginUrl, 'ltiLoginUrl');
	if (typeof parsed.listed !== 'boolean') throw new Error('listed must be a boolean');
	if (!Array.isArray(parsed.tags)) throw new Error('tags must be an array');
	if (parsed.tags.length > COURSE_CONFIGURATION_LIMITS.tags) {
		throw new Error('tags has too many values');
	}
	const tags = parsed.tags.map((tag, index) => parseTag(tag, index));
	ensureUnique(
		tags.map((tag) => tag.slug),
		'tag slugs'
	);
	const visibleTagSlugs = uniqueStringArray(
		parsed.visibleTagSlugs,
		TAG_SLUG,
		'visibleTagSlugs',
		false,
		COURSE_CONFIGURATION_LIMITS.tags
	);
	const knownTags = new Set(tags.map((tag) => tag.slug));
	if (visibleTagSlugs.some((tag) => !knownTags.has(tag))) {
		throw new Error('visibleTagSlugs contains an unknown tag');
	}
	if (!Array.isArray(parsed.graders)) throw new Error('graders must be an array');
	if (parsed.graders.length > COURSE_CONFIGURATION_LIMITS.graders) {
		throw new Error('graders has too many values');
	}
	const graders = parsed.graders.map((grader, index) =>
		parseGrader(grader, index, new Set(languages), knownTags, new Set(visibleTagSlugs))
	);
	ensureUnique(
		graders.map((grader) => grader.userId),
		'grader user ids'
	);
	const manualGradingExercises = uniquePositiveIntegerArray(
		parsed.manualGradingExercises,
		'manualGradingExercises',
		COURSE_CONFIGURATION_LIMITS.manualGradingExercises
	);

	const result: VersionedCourseConfiguration = {
		revision,
		schemaVersion,
		id,
		slug,
		name,
		languages,
		highlightLanguages,
		courseConfigUrl,
		templates,
		ltiLoginUrl,
		listed: parsed.listed,
		tags,
		visibleTagSlugs,
		graders,
		manualGradingExercises
	};
	if (encodedConfigurationBytes(result) > COURSE_CONFIGURATION_LIMITS.encodedBytes) {
		throw new Error('Configuration is too large');
	}
	return result;
}

function encodedConfigurationBytes(configuration: VersionedCourseConfiguration): number {
	const { revision: _, ...unversioned } = configuration;
	const backendShape = {
		...unversioned,
		graders: unversioned.graders.map((grader) => ({
			...grader,
			username: grader.username ?? '',
			fullName: grader.fullName ?? null,
			email: grader.email ?? null,
			role: grader.role ?? 'ASSISTANT'
		}))
	};
	return new TextEncoder().encode(JSON.stringify(backendShape)).byteLength;
}

function parseTemplateSettings(value: unknown): CourseTemplateSettings {
	const templates = record(value, 'templates');
	const unknownKeys = Object.keys(templates).filter(
		(key) => key !== 'automaticExtensions' && key !== 'extensions' && key !== 'excludedPathSegments'
	);
	if (unknownKeys.length > 0) throw new Error(`Unknown templates field: ${unknownKeys[0]}`);
	if (typeof templates.automaticExtensions !== 'boolean') {
		throw new Error('templates.automaticExtensions must be a boolean');
	}
	if (!Array.isArray(templates.extensions)) {
		throw new Error('templates.extensions must be an array');
	}
	let extensions = templates.extensions.map((entry, index) => {
		if (typeof entry !== 'string') {
			throw new Error(`templates.extensions[${index}] must be a string`);
		}
		const normalized = normalizeTemplateExtension(entry);
		if (!isValidTemplateExtension(normalized)) {
			throw new Error(`templates.extensions[${index}] has an invalid value`);
		}
		return normalized;
	});
	extensions = [...new Set(extensions)];
	if (extensions.length > 64) {
		throw new Error('templates.extensions contains too many entries');
	}
	if (templates.automaticExtensions && extensions.length > 0) {
		throw new Error('templates.extensions must be empty when automatic extensions are enabled');
	}
	if (!Array.isArray(templates.excludedPathSegments)) {
		throw new Error('templates.excludedPathSegments must be an array');
	}
	const excludedPathSegments = normalizeExcludedPathSegments(
		templates.excludedPathSegments.map((entry, index) => {
			const normalized = typeof entry === 'string' ? entry.trim().toLowerCase() : '';
			if (!isValidExcludedPathSegment(normalized)) {
				throw new Error(`templates.excludedPathSegments[${index}] has an invalid value`);
			}
			return normalized;
		})
	);
	if (excludedPathSegments.length > 64) {
		throw new Error('templates.excludedPathSegments contains too many entries');
	}
	return {
		automaticExtensions: templates.automaticExtensions,
		extensions,
		excludedPathSegments
	};
}

function record(value: unknown, label: string): Record<string, unknown> {
	if (typeof value !== 'object' || value === null || Array.isArray(value)) {
		throw new Error(`${label} must be an object`);
	}
	return value as Record<string, unknown>;
}

function positiveInteger(value: unknown, label: string): number {
	if (!Number.isSafeInteger(value) || (value as number) <= 0) {
		throw new Error(`${label} must be a positive integer`);
	}
	return value as number;
}

function nonEmptyString(value: unknown, label: string, maxLength?: number): string {
	if (typeof value !== 'string' || value.trim().length === 0) {
		throw new Error(`${label} must be a non-empty string`);
	}
	if (maxLength !== undefined && value.length > maxLength) {
		throw new Error(`${label} is too long`);
	}
	return value;
}

function nullableHttpUrl(value: unknown, label: string): string | null {
	if (value === null) return null;
	if (typeof value !== 'string') {
		throw new Error(`${label} must be an absolute HTTP(S) URL or null`);
	}
	if (value.length > COURSE_CONFIGURATION_LIMITS.urlChars) {
		throw new Error(`${label} is too long`);
	}
	const result = v.safeParse(absoluteHttpUrlSchema, value);
	if (!result.success) throw new Error(`${label} must be an absolute HTTP(S) URL or null`);
	return result.output;
}

function matchingString(value: unknown, pattern: RegExp, label: string): string {
	const text = nonEmptyString(value, label);
	if (!pattern.test(text)) throw new Error(`${label} has an invalid value`);
	return text;
}

function uniqueStringArray(
	value: unknown,
	pattern: RegExp,
	label: string,
	required = false,
	maxItems?: number
): string[] {
	if (!Array.isArray(value) || (required && value.length === 0)) {
		throw new Error(`${label} must be ${required ? 'a non-empty' : 'an'} array`);
	}
	if (maxItems !== undefined && value.length > maxItems) {
		throw new Error(`${label} has too many values`);
	}
	const values = value.map((entry) => matchingString(entry, pattern, label));
	ensureUnique(values, label);
	return values;
}

function ensureUnique(values: Array<string | number>, label: string) {
	if (new Set(values).size !== values.length) throw new Error(`${label} must be unique`);
}

function parseTag(value: unknown, index: number): AplusUserTag {
	const tag = record(value, `tags[${index}]`);
	const slug = matchingString(tag.slug, TAG_SLUG, `tags[${index}].slug`);
	const name = nonEmptyString(
		tag.name,
		`tags[${index}].name`,
		COURSE_CONFIGURATION_LIMITS.tagNameChars
	);
	if (typeof tag.description !== 'string') {
		throw new Error(`tags[${index}].description must be a string`);
	}
	if (tag.description.length > COURSE_CONFIGURATION_LIMITS.tagDescriptionChars) {
		throw new Error(`tags[${index}].description is too long`);
	}
	if (typeof tag.color !== 'string') {
		throw new Error(`tags[${index}].color must be a string`);
	}
	if (tag.color.length > COURSE_CONFIGURATION_LIMITS.tagColorChars) {
		throw new Error(`tags[${index}].color is too long`);
	}
	if (typeof tag.fontWhite !== 'boolean')
		throw new Error(`tags[${index}].fontWhite must be a boolean`);
	return { slug, name, description: tag.description, color: tag.color, fontWhite: tag.fontWhite };
}

function parseGrader(
	value: unknown,
	index: number,
	languages: Set<string>,
	tags: Set<string>,
	visibleTags: Set<string>
): CourseGrader {
	const grader = record(value, `graders[${index}]`);
	const unknownKeys = Object.keys(grader).filter(
		(key) =>
			![
				'userId',
				'languages',
				'feedbackTags',
				'gradingTags',
				'username',
				'fullName',
				'email',
				'role'
			].includes(key)
	);
	if (unknownKeys.length > 0) throw new Error(`Unknown graders[${index}] field: ${unknownKeys[0]}`);
	const userId = positiveInteger(grader.userId, `graders[${index}].userId`);
	const graderLanguages = uniqueStringArray(
		grader.languages,
		LANGUAGE_SLUG,
		`graders[${index}].languages`,
		false,
		COURSE_CONFIGURATION_LIMITS.languages
	);
	const feedbackTags = uniqueStringArray(
		grader.feedbackTags,
		TAG_SLUG,
		`graders[${index}].feedbackTags`,
		false,
		COURSE_CONFIGURATION_LIMITS.tags
	);
	const gradingTags = uniqueStringArray(
		grader.gradingTags,
		TAG_SLUG,
		`graders[${index}].gradingTags`,
		false,
		COURSE_CONFIGURATION_LIMITS.tags
	);
	if (graderLanguages.some((language) => !languages.has(language))) {
		throw new Error(`graders[${index}] contains an unconfigured language`);
	}
	if ([...feedbackTags, ...gradingTags].some((tag) => !tags.has(tag) || !visibleTags.has(tag))) {
		throw new Error(`graders[${index}] contains an unavailable tag`);
	}
	const username =
		grader.username === undefined
			? undefined
			: nonEmptyString(
					grader.username,
					`graders[${index}].username`,
					COURSE_CONFIGURATION_LIMITS.graderUsernameChars
				);
	if (
		grader.fullName !== undefined &&
		grader.fullName !== null &&
		typeof grader.fullName !== 'string'
	) {
		throw new Error(`graders[${index}].fullName must be a string or null`);
	}
	if (
		typeof grader.fullName === 'string' &&
		grader.fullName.length > COURSE_CONFIGURATION_LIMITS.graderFullNameChars
	) {
		throw new Error(`graders[${index}].fullName is too long`);
	}
	if (grader.email !== undefined && grader.email !== null && typeof grader.email !== 'string') {
		throw new Error(`graders[${index}].email must be a string or null`);
	}
	if (
		typeof grader.email === 'string' &&
		grader.email.length > COURSE_CONFIGURATION_LIMITS.graderEmailChars
	) {
		throw new Error(`graders[${index}].email is too long`);
	}
	const fullName = grader.fullName as string | null | undefined;
	const email = grader.email as string | null | undefined;
	const role = grader.role;
	if (role !== undefined && role !== 'ASSISTANT' && role !== 'TEACHER') {
		throw new Error(`graders[${index}].role must be ASSISTANT or TEACHER`);
	}
	return {
		userId,
		languages: graderLanguages,
		feedbackTags,
		gradingTags,
		...(username === undefined ? {} : { username }),
		...(fullName === undefined ? {} : { fullName }),
		...(email === undefined ? {} : { email }),
		...(role === undefined ? {} : { role })
	};
}

function uniquePositiveIntegerArray(value: unknown, label: string, maxItems: number): number[] {
	if (!Array.isArray(value)) throw new Error(`${label} must be an array`);
	if (value.length > maxItems) throw new Error(`${label} has too many values`);
	const values = value.map((entry, index) => positiveInteger(entry, `${label}[${index}]`));
	ensureUnique(values, label);
	return values;
}
