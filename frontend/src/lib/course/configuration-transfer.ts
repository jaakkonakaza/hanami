import {
	COURSE_SETTINGS_CSV_HEADER,
	type VersionedCourseConfiguration
} from './course-configuration-models';
import { parseCourseConfiguration } from './course-configuration-json';
import {
	EDITABLE_COURSE_CONFIGURATION_KEYS,
	editableCourseConfiguration,
	type EditableCourseConfiguration
} from './editable-course-configuration';
import { diagnosticAtJsonPath, parseJsonDocument } from '$lib/components/configuration-diagnostics';
import type { ConfigurationDiagnostic } from '$lib/components/configuration-editor';
import { parseSemicolonCsvDocument, SemicolonCsvParseError, type CsvRange } from './semicolon-csv';

export type CourseConfigurationTransferError = 'invalid_json' | 'unsupported_highlight_language';

export type GraderCsvTransferError = 'invalid_csv' | 'unavailable_tag';

type ValidationResult<T, E> =
	| { ok: true; value: T }
	| { ok: false; error: E; diagnostics?: ConfigurationDiagnostic[] };

function errorPath(message: string): Array<string | number> {
	const unknown = /^Unknown (?:(templates|graders\[(\d+)\]) )?field: (.+)$/.exec(message);
	if (unknown) {
		const prefix = unknown[1]
			? unknown[1].startsWith('graders')
				? ['graders', Number(unknown[2])]
				: [unknown[1]]
			: [];
		return [...prefix, unknown[3]];
	}
	const match =
		/(templates(?:\.[A-Za-z]+(?:\[\d+\])?)?|graders\[\d+\](?:\.[A-Za-z]+)?|tags\[\d+\](?:\.[A-Za-z]+)?|manualGradingExercises|visibleTagSlugs|highlightLanguages|courseConfigUrl|ltiLoginUrl|schemaVersion|revision|languages|listed|graders|tags|slug|name|id)/.exec(
			message
		);
	if (!match) return [];
	return [...match[1].matchAll(/([A-Za-z]+)|\[(\d+)\]/g)].map((part) =>
		part[1] ? part[1] : Number(part[2])
	);
}

export function validateCourseConfigurationTransfer(
	source: string,
	current: VersionedCourseConfiguration,
	supportedHighlightLanguages: ReadonlySet<string>
): ValidationResult<EditableCourseConfiguration, CourseConfigurationTransferError> {
	const document = parseJsonDocument(source);
	if (!document.valid) {
		return { ok: false, error: 'invalid_json', diagnostics: document.diagnostics };
	}
	if (
		typeof document.value !== 'object' ||
		document.value === null ||
		Array.isArray(document.value)
	) {
		return {
			ok: false,
			error: 'invalid_json',
			diagnostics: [
				diagnosticAtJsonPath(source, document.root, [], 'Course settings must be a JSON object.')
			]
		};
	}
	const editable = document.value as Record<string, unknown>;
	const editableKeys = new Set<string>(EDITABLE_COURSE_CONFIGURATION_KEYS);
	const unknownKey = Object.keys(editable).find((key) => !editableKeys.has(key));
	if (unknownKey) {
		return {
			ok: false,
			error: 'invalid_json',
			diagnostics: [
				diagnosticAtJsonPath(
					source,
					document.root,
					[unknownKey],
					`"${unknownKey}" is managed elsewhere and cannot be changed here.`
				)
			]
		};
	}
	const missingKey = EDITABLE_COURSE_CONFIGURATION_KEYS.find((key) => !(key in editable));
	if (missingKey) {
		return {
			ok: false,
			error: 'invalid_json',
			diagnostics: [
				diagnosticAtJsonPath(source, document.root, [], `The "${missingKey}" setting is required.`)
			]
		};
	}
	const importedLanguages = Array.isArray(editable.languages)
		? editable.languages.filter((language): language is string => typeof language === 'string')
		: current.languages;
	const importedVisibleTags = new Set(
		Array.isArray(editable.visibleTagSlugs)
			? editable.visibleTagSlugs.filter((tag): tag is string => typeof tag === 'string')
			: current.visibleTagSlugs
	);
	let value: VersionedCourseConfiguration;
	try {
		value = parseCourseConfiguration({
			...current,
			...editable,
			graders: current.graders.map((grader) => ({
				...grader,
				languages: grader.languages.filter((language) => importedLanguages.includes(language)),
				feedbackTags: grader.feedbackTags.filter((tag) => importedVisibleTags.has(tag)),
				gradingTags: grader.gradingTags.filter((tag) => importedVisibleTags.has(tag))
			}))
		});
	} catch (error) {
		const message = error instanceof Error ? error.message : 'Invalid course configuration.';
		return {
			ok: false,
			error: 'invalid_json',
			diagnostics: [diagnosticAtJsonPath(source, document.root, errorPath(message), message)]
		};
	}
	const unsupportedLanguageIndex = value.highlightLanguages.findIndex(
		(language) => !supportedHighlightLanguages.has(language)
	);
	if (unsupportedLanguageIndex >= 0) {
		return {
			ok: false,
			error: 'unsupported_highlight_language',
			diagnostics: [
				diagnosticAtJsonPath(
					source,
					document.root,
					['highlightLanguages', unsupportedLanguageIndex],
					'This syntax-highlighting language is not available.'
				)
			]
		};
	}
	return { ok: true, value: editableCourseConfiguration(value) };
}

function diagnosticAtRange(
	source: string,
	range: CsvRange | undefined,
	message: string
): ConfigurationDiagnostic {
	const from = Math.min(range?.from ?? 0, source.length);
	const to = Math.max(from, Math.min(range?.to ?? source.length, source.length));
	return {
		from,
		to: to === from && source.length > 0 ? Math.min(from + 1, source.length) : to,
		message,
		severity: 'error'
	};
}

export function validateGraderCsvTransfer(
	source: string,
	current: VersionedCourseConfiguration
): ValidationResult<string, GraderCsvTransferError> {
	let document: ReturnType<typeof parseSemicolonCsvDocument>;
	try {
		document = parseSemicolonCsvDocument(source);
	} catch (error) {
		const offset = error instanceof SemicolonCsvParseError ? error.offset : 0;
		return {
			ok: false,
			error: 'invalid_csv',
			diagnostics: [
				diagnosticAtRange(
					source,
					{ from: offset, to: offset + 1 },
					error instanceof Error ? error.message : 'Invalid CSV syntax.'
				)
			]
		};
	}
	const { rows, cellRanges, rowRanges } = document;
	if (rows.length === 0 || rows[0].join(';') !== COURSE_SETTINGS_CSV_HEADER) {
		return {
			ok: false,
			error: 'invalid_csv',
			diagnostics: [
				diagnosticAtRange(
					source,
					rowRanges[0],
					`Expected the header ${COURSE_SETTINGS_CSV_HEADER}.`
				)
			]
		};
	}
	const malformedRowIndex = rows.slice(1).findIndex((row) => row.length !== 4);
	if (malformedRowIndex >= 0) {
		const rowIndex = malformedRowIndex + 1;
		return {
			ok: false,
			error: 'invalid_csv',
			diagnostics: [
				diagnosticAtRange(source, rowRanges[rowIndex], 'Expected four semicolon-separated fields.')
			]
		};
	}
	const emptyEmailIndex = rows.slice(1).findIndex((row) => row[0].trim() === '');
	if (emptyEmailIndex >= 0) {
		const rowIndex = emptyEmailIndex + 1;
		return {
			ok: false,
			error: 'invalid_csv',
			diagnostics: [diagnosticAtRange(source, cellRanges[rowIndex]?.[0], 'Enter an email address.')]
		};
	}
	const availableTags = new Set(current.visibleTagSlugs);
	for (let rowIndex = 1; rowIndex < rows.length; rowIndex += 1) {
		for (const columnIndex of [2, 3]) {
			const tags = rows[rowIndex][columnIndex]
				.split(',')
				.map((tag) => tag.trim())
				.filter(Boolean);
			const unavailable = tags.find((tag) => !availableTags.has(tag));
			if (unavailable) {
				return {
					ok: false,
					error: 'unavailable_tag',
					diagnostics: [
						diagnosticAtRange(
							source,
							cellRanges[rowIndex]?.[columnIndex],
							`The tag "${unavailable}" is not available in the course.`
						)
					]
				};
			}
		}
	}
	return { ok: true, value: source.endsWith('\n') ? source : `${source}\n` };
}
