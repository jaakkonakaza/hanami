import * as v from 'valibot';
import { isGeneratedId } from '$lib/utils/generated-id';

export const STUDENT_DOCUMENT_PAGE_LIMIT = 100;
export const STUDENT_ASSESSMENT_PAGE_LIMIT = 20;
export const STUDENT_FEEDBACK_PAGE_LIMIT = 20;
export const STUDENT_DOCUMENT_CURSOR_MAX_CHARS = 64;
export const STUDENT_ASSESSMENT_CURSOR_MAX_CHARS = 96;

const MAX_SAFE_INTEGER = BigInt(Number.MAX_SAFE_INTEGER);
const NON_NEGATIVE_INTEGER_PATTERN = /^(?:0|[1-9]\d*)$/;
const POSITIVE_INTEGER_PATTERN = /^[1-9]\d*$/;

function isSafeIntegerComponent(value: string, pattern: RegExp): boolean {
	return pattern.test(value) && BigInt(value) <= MAX_SAFE_INTEGER;
}

export const studentDocumentCursorSchema = v.pipe(
	v.string(),
	v.minLength(1),
	v.maxLength(STUDENT_DOCUMENT_CURSOR_MAX_CHARS),
	v.check((cursor) => {
		const [updatedAtMillis, id, ...extra] = cursor.split(':');
		return (
			extra.length === 0 &&
			updatedAtMillis !== undefined &&
			isSafeIntegerComponent(updatedAtMillis, NON_NEGATIVE_INTEGER_PATTERN) &&
			isGeneratedId(id)
		);
	}, 'Invalid student document cursor')
);

export const studentAssessmentCursorSchema = v.pipe(
	v.string(),
	v.minLength(1),
	v.maxLength(STUDENT_ASSESSMENT_CURSOR_MAX_CHARS),
	v.check((cursor) => {
		const [sentAtMillis, exerciseId, studentId, ...extra] = cursor.split(':');
		return (
			extra.length === 0 &&
			sentAtMillis !== undefined &&
			exerciseId !== undefined &&
			studentId !== undefined &&
			isSafeIntegerComponent(sentAtMillis, POSITIVE_INTEGER_PATTERN) &&
			isSafeIntegerComponent(exerciseId, POSITIVE_INTEGER_PATTERN) &&
			isSafeIntegerComponent(studentId, POSITIVE_INTEGER_PATTERN)
		);
	}, 'Invalid student assessment cursor')
);
