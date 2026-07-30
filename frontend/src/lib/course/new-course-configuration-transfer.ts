import type { ConfigurationValidation } from '$lib/components/configuration-editor';
import { m } from '$lib/paraglide/messages';
import { COURSE_SETTINGS_CSV_HEADER } from './course-configuration-models';
import {
	COURSE_CONFIGURATION_LIMITS,
	HIGHLIGHT_LANGUAGE_ID,
	LANGUAGE_SLUG
} from './course-configuration-validation';
import { buildNewCourseDraftPayload } from './new-course-draft';
import { parseSemicolonCsvDocument } from './semicolon-csv';

export type NewCourseConfigurationState = {
	course: { id: number };
	copyFromCourseId: number | null;
	slug: string;
	name: string;
	languages: string[];
	highlightLanguages: string[];
	courseConfigUrl: string;
	visibleTagSlugs: string[];
	availableTags: { slug: string }[];
	listed: boolean;
	graders: {
		userId: number;
		languages: string[];
		feedbackTags: string[];
		gradingTags: string[];
	}[];
	graderEmails: Record<number, string>;
};

export type EditableNewCourseConfiguration = {
	slug: string;
	name: string;
	languages: string[];
	highlightLanguages: string[];
	courseConfigUrl: string | null;
	visibleTagSlugs: string[];
	listed: boolean;
};

const JSON_KEYS = new Set<keyof EditableNewCourseConfiguration>([
	'slug',
	'name',
	'languages',
	'highlightLanguages',
	'courseConfigUrl',
	'visibleTagSlugs',
	'listed'
]);

function newCourseConfiguration(
	state: NewCourseConfigurationState
): EditableNewCourseConfiguration {
	return {
		slug: state.slug,
		name: state.name,
		languages: [...state.languages],
		highlightLanguages: [...state.highlightLanguages],
		courseConfigUrl: state.courseConfigUrl.trim() || null,
		visibleTagSlugs: [...state.visibleTagSlugs],
		listed: state.listed
	};
}

export function formatNewCourseConfiguration(state: NewCourseConfigurationState): string {
	return `${JSON.stringify(newCourseConfiguration(state), null, 2)}\n`;
}

export function validateNewCourseConfiguration(
	source: string,
	state: NewCourseConfigurationState,
	supportedHighlightLanguages: readonly string[]
): ConfigurationValidation<EditableNewCourseConfiguration> {
	let value: unknown;
	try {
		value = JSON.parse(source);
	} catch {
		return { valid: false, error: m.settings_transfer_invalid_json() };
	}
	if (!value || typeof value !== 'object' || Array.isArray(value)) {
		return { valid: false, error: m.settings_transfer_invalid_json() };
	}
	const record = value as Record<string, unknown>;
	if (
		Object.keys(record).some((key) => !JSON_KEYS.has(key as keyof EditableNewCourseConfiguration))
	) {
		return { valid: false, error: m.settings_transfer_invalid_json() };
	}
	if ([...JSON_KEYS].some((key) => !(key in record))) {
		return { valid: false, error: m.settings_transfer_invalid_json() };
	}
	if (
		typeof record.slug !== 'string' ||
		typeof record.name !== 'string' ||
		!isStringArray(record.languages) ||
		!isStringArray(record.highlightLanguages) ||
		!(record.courseConfigUrl === null || typeof record.courseConfigUrl === 'string') ||
		!isStringArray(record.visibleTagSlugs) ||
		typeof record.listed !== 'boolean'
	) {
		return { valid: false, error: m.settings_transfer_invalid_json() };
	}
	const candidate = record as EditableNewCourseConfiguration;
	if (
		candidate.name.length > COURSE_CONFIGURATION_LIMITS.nameChars ||
		candidate.languages.length > COURSE_CONFIGURATION_LIMITS.languages ||
		candidate.languages.some((language) => !LANGUAGE_SLUG.test(language)) ||
		new Set(candidate.languages).size !== candidate.languages.length ||
		candidate.highlightLanguages.length > COURSE_CONFIGURATION_LIMITS.highlightLanguages ||
		candidate.highlightLanguages.some((language) => !HIGHLIGHT_LANGUAGE_ID.test(language)) ||
		new Set(candidate.highlightLanguages).size !== candidate.highlightLanguages.length ||
		candidate.visibleTagSlugs.length > COURSE_CONFIGURATION_LIMITS.tags ||
		new Set(candidate.visibleTagSlugs).size !== candidate.visibleTagSlugs.length ||
		(candidate.courseConfigUrl?.length ?? 0) > COURSE_CONFIGURATION_LIMITS.urlChars
	) {
		return { valid: false, error: m.settings_transfer_invalid_json() };
	}
	if (
		candidate.highlightLanguages.some((language) => !supportedHighlightLanguages.includes(language))
	) {
		return {
			valid: false,
			error: m.settings_transfer_unsupported_highlight_language()
		};
	}
	const payload = buildNewCourseDraftPayload({
		courseId: state.course.id,
		copyFromCourseId: state.copyFromCourseId,
		slug: candidate.slug,
		name: candidate.name,
		languages: candidate.languages,
		highlightLanguages: candidate.highlightLanguages,
		listed: candidate.listed,
		courseConfigUrl: candidate.courseConfigUrl ?? '',
		visibleTagSlugs: candidate.visibleTagSlugs,
		availableTagSlugs: state.availableTags.map((tag) => tag.slug),
		graders: state.graders
	});
	return payload
		? {
				valid: true,
				value: {
					slug: payload.slug,
					name: payload.name,
					languages: payload.languages,
					highlightLanguages: payload.highlightLanguages,
					courseConfigUrl: payload.courseConfigUrl,
					visibleTagSlugs: payload.visibleTagSlugs,
					listed: payload.listed
				}
			}
		: { valid: false, error: m.settings_new_course_invalid() };
}

function isStringArray(value: unknown): value is string[] {
	return Array.isArray(value) && value.every((item) => typeof item === 'string');
}

export type NewCourseGraderCsvRow = {
	email: string;
	languages: string[];
	feedbackTags: string[];
	gradingTags: string[];
};

export function validateNewCourseGraderCsv(
	source: string,
	state: NewCourseConfigurationState
): ConfigurationValidation<NewCourseGraderCsvRow[]> {
	let rows: string[][];
	try {
		rows = parseSemicolonCsvDocument(source).rows;
	} catch {
		return { valid: false, error: m.settings_transfer_invalid_csv() };
	}
	if (rows.length === 0 || rows[0].join(';') !== COURSE_SETTINGS_CSV_HEADER) {
		return { valid: false, error: m.settings_transfer_invalid_csv() };
	}
	const graderRows = rows.slice(1);
	if (graderRows.length > COURSE_CONFIGURATION_LIMITS.graders) {
		return { valid: false, error: m.settings_transfer_invalid_csv() };
	}
	const visibleTags = new Set(state.visibleTagSlugs);
	const languages = new Set(state.languages);
	const parsed: NewCourseGraderCsvRow[] = [];
	for (const row of graderRows) {
		if (
			row.length !== 4 ||
			!row[0].trim() ||
			row[0].trim().length > COURSE_CONFIGURATION_LIMITS.graderEmailChars
		) {
			return { valid: false, error: m.settings_transfer_invalid_csv() };
		}
		const split = (value: string) =>
			value
				.split(',')
				.map((item) => item.trim())
				.filter(Boolean);
		const candidate = {
			email: row[0].trim(),
			languages: split(row[1]),
			feedbackTags: split(row[2]),
			gradingTags: split(row[3])
		};
		if (
			candidate.languages.some((language) => !languages.has(language)) ||
			[...candidate.feedbackTags, ...candidate.gradingTags].some((tag) => !visibleTags.has(tag))
		) {
			return { valid: false, error: m.settings_transfer_unavailable_tags() };
		}
		parsed.push(candidate);
	}
	return { valid: true, value: parsed };
}

function csvCell(value: string): string {
	return /[;"\r\n]/.test(value) ? `"${value.replaceAll('"', '""')}"` : value;
}

export function formatNewCourseGraderCsv(state: NewCourseConfigurationState): string {
	const rows = state.graders.map((grader) => {
		const email = state.graderEmails[grader.userId] ?? '';
		return [
			email,
			grader.languages.join(','),
			grader.feedbackTags.join(','),
			grader.gradingTags.join(',')
		]
			.map(csvCell)
			.join(';');
	});
	return `${COURSE_SETTINGS_CSV_HEADER}\n${rows.length > 0 ? `${rows.join('\n')}\n` : ''}`;
}
