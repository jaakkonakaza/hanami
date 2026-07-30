import * as v from 'valibot';
import { nonNegativeSafeIntegerSchema, positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { boundedPageSchema } from '$lib/http/pagination-schema';
import { m } from '$lib/paraglide/messages';
import { generatedIdSchema } from '$lib/utils/generated-id';
import {
	CODE_QUESTION_MAX_ANNOTATION_LINE_SPAN,
	CODE_QUESTION_MAX_CURSOR_CHARS,
	CODE_QUESTION_MAX_FILE_BYTES,
	CODE_QUESTION_MAX_FILES,
	CODE_QUESTION_MAX_LINE_CHARS,
	CODE_QUESTION_MAX_LINES,
	CODE_QUESTION_MAX_LIST_PAGE_SIZE,
	CODE_QUESTION_MAX_QUESTION_CHARS,
	CODE_QUESTION_MAX_QUESTIONS,
	CODE_QUESTION_MAX_TITLE_CHARS,
	CODE_QUESTION_MAX_TOTAL_FILE_BYTES,
	CODE_QUESTION_RETENTION_DAYS
} from './constants';

export const codeQuestionIdSchema = generatedIdSchema;
const nullableString = v.nullable(v.string());

function isBidiControl(code: number): boolean {
	return (
		(code >= 0x202a && code <= 0x202e) ||
		(code >= 0x2066 && code <= 0x2069) ||
		code === 0x200e ||
		code === 0x200f ||
		code === 0x061c
	);
}

function containsUnsafeInlineTextCharacter(value: string): boolean {
	for (const character of value) {
		const code = character.charCodeAt(0);
		if (code <= 0x1f || (code >= 0x7f && code <= 0x9f) || isBidiControl(code)) return true;
	}
	return false;
}

function containsUnsafeMultilineTextCharacter(value: string): boolean {
	for (const character of value) {
		const code = character.charCodeAt(0);
		const unsupportedControl =
			(code <= 0x1f && code !== 0x09 && code !== 0x0a && code !== 0x0c && code !== 0x0d) ||
			(code >= 0x7f && code <= 0x9f);
		if (unsupportedControl || isBidiControl(code)) return true;
	}
	return false;
}

const optionalAnnotationLine = v.optional(
	v.pipe(
		v.nullable(v.pipe(positiveSafeIntegerSchema, v.maxValue(CODE_QUESTION_MAX_LINES))),
		v.transform((value) => value ?? undefined)
	)
);
const optionalAnnotationColumn = v.optional(
	v.pipe(
		v.nullable(v.pipe(positiveSafeIntegerSchema, v.maxValue(CODE_QUESTION_MAX_LINE_CHARS + 1))),
		v.transform((value) => value ?? undefined)
	)
);

const codeQuestionRegionSchema = v.pipe(
	v.object({
		startLine: v.pipe(positiveSafeIntegerSchema, v.maxValue(CODE_QUESTION_MAX_LINES)),
		startColumn: optionalAnnotationColumn,
		endLine: optionalAnnotationLine,
		endColumn: optionalAnnotationColumn
	}),
	v.check(
		(region) => (region.endLine ?? region.startLine) >= region.startLine,
		'Question region must not be reversed'
	),
	v.check(
		(region) =>
			(region.endLine ?? region.startLine) - region.startLine <
			CODE_QUESTION_MAX_ANNOTATION_LINE_SPAN,
		'Question region spans too many lines'
	),
	v.check(
		(region) =>
			(region.endLine ?? region.startLine) !== region.startLine ||
			region.startColumn === undefined ||
			region.endColumn === undefined ||
			region.endColumn >= region.startColumn,
		'Question region must not be reversed'
	)
);

export const codeQuestionSchema = v.object({
	id: codeQuestionIdSchema,
	fileId: codeQuestionIdSchema,
	region: codeQuestionRegionSchema,
	markdown: v.pipe(
		v.string(),
		v.minLength(1),
		v.maxLength(CODE_QUESTION_MAX_QUESTION_CHARS),
		v.check((value) => value.trim().length > 0),
		v.check((value) => !containsUnsafeMultilineTextCharacter(value))
	)
});

export type CodeQuestionTitleProblem = 'required' | 'too_long' | 'unsafe';

export function codeQuestionTitleProblem(value: string): CodeQuestionTitleProblem | null {
	const normalized = value.trim();
	if (normalized.length === 0) return 'required';
	if (normalized.length > CODE_QUESTION_MAX_TITLE_CHARS) return 'too_long';
	if (containsUnsafeInlineTextCharacter(normalized)) return 'unsafe';
	return null;
}

const codeQuestionTitleSchema = v.pipe(
	v.string(),
	v.trim(),
	v.minLength(1, () => m.code_questions_title_required()),
	v.maxLength(CODE_QUESTION_MAX_TITLE_CHARS, () => m.code_questions_title_too_long()),
	v.check(
		(value) => codeQuestionTitleProblem(value) === null,
		() => m.code_questions_title_unsafe()
	)
);

export const codeQuestionSummarySchema = v.object({
	id: codeQuestionIdSchema,
	studentUserId: positiveSafeIntegerSchema,
	studentUsername: nullableString,
	studentName: nullableString,
	participantPageUrl: nullableString,
	title: v.string(),
	fileCount: v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(CODE_QUESTION_MAX_FILES)),
	questionCount: v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(CODE_QUESTION_MAX_QUESTIONS)),
	contentBytes: v.pipe(
		nonNegativeSafeIntegerSchema,
		v.maxValue(CODE_QUESTION_MAX_TOTAL_FILE_BYTES)
	),
	createdAtMillis: positiveSafeIntegerSchema,
	updatedAtMillis: positiveSafeIntegerSchema,
	expiresAtMillis: positiveSafeIntegerSchema
});

export const codeQuestionCursorSchema = v.pipe(
	v.string(),
	v.minLength(1),
	v.maxLength(CODE_QUESTION_MAX_CURSOR_CHARS),
	v.regex(/^(?:question|files|questions|expires)\.(?:asc|desc)\.[0-9A-Za-z_-]*\.[0-9A-Za-z]{12}$/)
);

export const codeQuestionListSchema = boundedPageSchema(
	codeQuestionSummarySchema,
	CODE_QUESTION_MAX_LIST_PAGE_SIZE,
	codeQuestionCursorSchema
);

export const codeQuestionFileManifestSchema = v.object({
	id: codeQuestionIdSchema,
	path: v.string(),
	byteSize: v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(CODE_QUESTION_MAX_FILE_BYTES)),
	lineCount: v.pipe(nonNegativeSafeIntegerSchema, v.maxValue(CODE_QUESTION_MAX_LINES))
});

export const codeQuestionDetailSchema = v.object({
	summary: codeQuestionSummarySchema,
	files: v.pipe(v.array(codeQuestionFileManifestSchema), v.maxLength(CODE_QUESTION_MAX_FILES)),
	questions: v.pipe(v.array(codeQuestionSchema), v.maxLength(CODE_QUESTION_MAX_QUESTIONS)),
	editable: v.boolean()
});

export const codeQuestionFilesChangedSchema = v.object({
	files: v.array(codeQuestionFileManifestSchema),
	updatedAtMillis: positiveSafeIntegerSchema
});

export const createdCodeQuestionSchema = v.object({
	id: codeQuestionIdSchema,
	updatedAtMillis: positiveSafeIntegerSchema
});

const codeQuestionFilesSchema = v.pipe(
	v.array(v.file()),
	v.minLength(1, () => m.code_questions_files_required()),
	v.maxLength(CODE_QUESTION_MAX_FILES, () => m.code_questions_files_count()),
	v.check(
		(files) => files.every((file) => file.size <= CODE_QUESTION_MAX_FILE_BYTES),
		() => m.code_questions_file_too_large()
	),
	v.check(
		(files) =>
			files.reduce((total, file) => total + file.size, 0) <= CODE_QUESTION_MAX_TOTAL_FILE_BYTES,
		() => m.code_questions_files_too_large()
	)
);

export const createCodeQuestionSchema = v.object({
	courseId: positiveSafeIntegerSchema,
	courseSlug: v.pipe(v.string(), v.minLength(1)),
	title: codeQuestionTitleSchema,
	retentionDays: v.picklist(['1', '7', '30', '90', '180'], () =>
		m.code_questions_retention_invalid()
	),
	files: codeQuestionFilesSchema
});

export const addCodeQuestionFilesSchema = v.object({
	courseId: positiveSafeIntegerSchema,
	requestId: codeQuestionIdSchema,
	expectedUpdatedAtMillis: positiveSafeIntegerSchema,
	files: codeQuestionFilesSchema
});

export const deleteCodeQuestionFileSchema = v.object({
	courseId: positiveSafeIntegerSchema,
	requestId: codeQuestionIdSchema,
	fileId: codeQuestionIdSchema,
	expectedUpdatedAtMillis: positiveSafeIntegerSchema
});

export const updateCodeQuestionSchema = v.object({
	courseId: positiveSafeIntegerSchema,
	requestId: codeQuestionIdSchema,
	expectedUpdatedAtMillis: positiveSafeIntegerSchema,
	title: codeQuestionTitleSchema,
	retentionDays: v.picklist(CODE_QUESTION_RETENTION_DAYS),
	questions: v.pipe(v.array(codeQuestionSchema), v.maxLength(CODE_QUESTION_MAX_QUESTIONS))
});
