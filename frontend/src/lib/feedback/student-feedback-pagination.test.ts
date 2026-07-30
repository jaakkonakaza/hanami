import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import {
	studentAssessmentCursorSchema,
	studentDocumentCursorSchema,
	STUDENT_ASSESSMENT_CURSOR_MAX_CHARS,
	STUDENT_ASSESSMENT_PAGE_LIMIT,
	STUDENT_DOCUMENT_CURSOR_MAX_CHARS,
	STUDENT_DOCUMENT_PAGE_LIMIT,
	STUDENT_FEEDBACK_PAGE_LIMIT
} from './student-feedback-pagination';

const backendDocumentSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/feedback/DocumentSummary.kt', import.meta.url),
	'utf8'
);
const backendAssessmentSource = readFileSync(
	new URL('../../../../backend/src/main/kotlin/grading/AssessmentPages.kt', import.meta.url),
	'utf8'
);

function backendLimit(source: string, name: string): number {
	const match = source.match(new RegExp(`const val ${name} = ([0-9][0-9_]*)`));
	if (!match) throw new Error(`Missing backend student-feedback limit ${name}`);
	return Number(match[1].replaceAll('_', ''));
}

describe('student feedback pagination', () => {
	it('pins page and cursor limits to the backend contracts', () => {
		expect(STUDENT_DOCUMENT_PAGE_LIMIT).toBe(
			backendLimit(backendDocumentSource, 'STUDENT_DOCUMENT_PAGE_SIZE')
		);
		expect(STUDENT_ASSESSMENT_PAGE_LIMIT).toBe(
			backendLimit(backendAssessmentSource, 'STUDENT_ASSESSMENT_PAGE_SIZE')
		);
		expect(STUDENT_DOCUMENT_CURSOR_MAX_CHARS).toBe(
			backendLimit(backendDocumentSource, 'MAX_STUDENT_DOCUMENT_CURSOR_CHARS')
		);
		expect(STUDENT_ASSESSMENT_CURSOR_MAX_CHARS).toBe(
			backendLimit(backendAssessmentSource, 'MAX_STUDENT_ASSESSMENT_CURSOR_CHARS')
		);
		expect(STUDENT_FEEDBACK_PAGE_LIMIT).toBe(STUDENT_ASSESSMENT_PAGE_LIMIT);
	});

	it('accepts emitted cursor formats and rejects malformed components', () => {
		expect(v.safeParse(studentDocumentCursorSchema, '0:Document0001').success).toBe(true);
		expect(
			v.safeParse(studentDocumentCursorSchema, `${Number.MAX_SAFE_INTEGER}:Document0001`).success
		).toBe(true);
		expect(
			v.safeParse(
				studentAssessmentCursorSchema,
				`${Number.MAX_SAFE_INTEGER}:${Number.MAX_SAFE_INTEGER}:${Number.MAX_SAFE_INTEGER}`
			).success
		).toBe(true);

		for (const cursor of [
			'01:Document0001',
			'1:document-1',
			'9007199254740992:Document0001',
			'1:2:3'
		]) {
			expect(v.safeParse(studentDocumentCursorSchema, cursor).success).toBe(false);
		}
		for (const cursor of [
			'0:1:1',
			'1:0:1',
			'1:1:0',
			'01:1:1',
			'1:1:9007199254740992',
			'1:2',
			'1:2:3:4'
		]) {
			expect(v.safeParse(studentAssessmentCursorSchema, cursor).success).toBe(false);
		}
	});
});
