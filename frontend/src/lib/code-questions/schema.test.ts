import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import { GENERATED_ID_PATTERN } from '$lib/utils/generated-id';
import {
	codeQuestionTitleProblem,
	codeQuestionDetailSchema,
	codeQuestionListSchema,
	createdCodeQuestionSchema,
	createCodeQuestionSchema,
	updateCodeQuestionSchema
} from './schema';
import {
	CODE_QUESTION_MAX_FILE_BYTES,
	CODE_QUESTION_MAX_FILES,
	CODE_QUESTION_MAX_CURSOR_CHARS,
	CODE_QUESTION_MAX_LINES,
	CODE_QUESTION_MAX_LIST_PAGE_SIZE,
	CODE_QUESTION_MAX_QUESTIONS,
	CODE_QUESTION_MAX_TOTAL_FILE_BYTES
} from './constants';

const requestId = 'Abcdef123456';
const annotationId = 'Question0001';

describe('code-question persistence boundary', () => {
	it('accepts the supported retention choices and annotated regions', () => {
		const result = v.safeParse(updateCodeQuestionSchema, {
			courseId: 1,
			requestId,
			expectedUpdatedAtMillis: 10,
			title: 'Question',
			retentionDays: 180,
			questions: [
				{
					id: annotationId,
					fileId: requestId,
					region: { startLine: 1, endLine: 2 },
					markdown: 'Why?'
				}
			]
		});
		expect(result.success).toBe(true);
	});

	it('rejects unsupported retention and malformed public ids', () => {
		expect(GENERATED_ID_PATTERN.test('../secret')).toBe(false);
		expect(
			v.safeParse(updateCodeQuestionSchema, {
				courseId: 1,
				requestId: '../secret',
				expectedUpdatedAtMillis: 10,
				title: 'Question',
				retentionDays: 365,
				questions: []
			}).success
		).toBe(false);
	});

	it('rejects reversed question regions', () => {
		expect(
			v.safeParse(updateCodeQuestionSchema, {
				courseId: 1,
				requestId,
				expectedUpdatedAtMillis: 10,
				title: 'Question',
				retentionDays: 7,
				questions: [
					{
						id: annotationId,
						fileId: requestId,
						region: { startLine: 5, endLine: 2 },
						markdown: 'Why?'
					}
				]
			}).success
		).toBe(false);
	});

	it('rejects excessive regions and unsafe text', () => {
		const input = (overrides: Record<string, unknown>) => ({
			courseId: 1,
			requestId,
			expectedUpdatedAtMillis: 10,
			title: 'Question',
			retentionDays: 7,
			questions: [],
			...overrides
		});
		expect(v.safeParse(updateCodeQuestionSchema, input({ title: 'Question\u0000' })).success).toBe(
			false
		);
		expect(
			v.safeParse(
				updateCodeQuestionSchema,
				input({
					questions: [
						{
							id: annotationId,
							fileId: requestId,
							region: { startLine: 1, endLine: 201 },
							markdown: 'Why?'
						}
					]
				})
			).success
		).toBe(false);
		const questionInput = (markdown: string) =>
			input({
				questions: [
					{
						id: annotationId,
						fileId: requestId,
						region: { startLine: 1 },
						markdown
					}
				]
			});
		expect(v.safeParse(updateCodeQuestionSchema, questionInput('   ')).success).toBe(false);
		expect(v.safeParse(updateCodeQuestionSchema, questionInput('Why?\u0007')).success).toBe(false);
	});

	it('classifies title validation problems for inline editing', () => {
		expect(codeQuestionTitleProblem('   ')).toBe('required');
		expect(codeQuestionTitleProblem('a'.repeat(121))).toBe('too_long');
		expect(codeQuestionTitleProblem('Question\u202e')).toBe('unsafe');
		expect(codeQuestionTitleProblem(' Question ')).toBeNull();
	});

	it('bounds individual and total upload sizes before submission', () => {
		const input = (files: File[]) => ({
			courseId: 1,
			courseSlug: 'course',
			title: 'Question',
			retentionDays: '180',
			files
		});
		expect(
			v.safeParse(
				createCodeQuestionSchema,
				input([new File([new Uint8Array(512 * 1024 + 1)], 'large.txt')])
			).success
		).toBe(false);
		expect(
			v.safeParse(
				createCodeQuestionSchema,
				input([
					new File([new Uint8Array(512 * 1024)], 'one.txt'),
					new File([new Uint8Array(512 * 1024)], 'two.txt')
				])
			).success
		).toBe(true);
	});

	it('requires explicit nullable fields at the serialized backend boundary', () => {
		const summary = {
			id: requestId,
			studentUserId: 12,
			studentUsername: 'student',
			studentName: null,
			participantPageUrl: null,
			title: 'Question',
			fileCount: 1,
			questionCount: 0,
			contentBytes: 3,
			createdAtMillis: 1,
			updatedAtMillis: 1,
			expiresAtMillis: 2
		};
		expect(
			v.safeParse(codeQuestionListSchema, { items: [summary], nextCursor: null }).success
		).toBe(true);
		expect(v.safeParse(codeQuestionListSchema, { items: [summary] }).success).toBe(false);
		expect(
			v.safeParse(codeQuestionDetailSchema, {
				summary: { ...summary, participantPageUrl: undefined },
				files: [],
				questions: [],
				editable: true
			}).success
		).toBe(false);
		const detail = v.parse(codeQuestionDetailSchema, {
			summary,
			files: [],
			questions: [
				{
					id: annotationId,
					fileId: requestId,
					region: {
						startLine: 1,
						startColumn: null,
						endLine: null,
						endColumn: null
					},
					markdown: 'Why?'
				}
			],
			editable: true
		});
		expect(detail.questions[0]?.region).toEqual({
			startLine: 1,
			startColumn: undefined,
			endLine: undefined,
			endColumn: undefined
		});
	});

	it('accepts the maximum list page and cursor, then rejects either overflow', () => {
		const summary = {
			id: requestId,
			studentUserId: 12,
			studentUsername: 'student',
			studentName: null,
			participantPageUrl: null,
			title: 'Question',
			fileCount: 1,
			questionCount: 0,
			contentBytes: 3,
			createdAtMillis: 1,
			updatedAtMillis: 1,
			expiresAtMillis: 2
		};
		const items = Array.from({ length: CODE_QUESTION_MAX_LIST_PAGE_SIZE }, () => summary);
		const fixedCursorChars = 'expires.asc..'.length + requestId.length;
		const maximumCursor = `expires.asc.${'a'.repeat(
			CODE_QUESTION_MAX_CURSOR_CHARS - fixedCursorChars
		)}.${requestId}`;

		expect(v.safeParse(codeQuestionListSchema, { items, nextCursor: maximumCursor }).success).toBe(
			true
		);
		expect(
			v.safeParse(codeQuestionListSchema, {
				items: [...items, summary],
				nextCursor: null
			}).success
		).toBe(false);
		expect(
			v.safeParse(codeQuestionListSchema, {
				items: [],
				nextCursor: `${maximumCursor}a`
			}).success
		).toBe(false);
		expect(
			v.safeParse(codeQuestionListSchema, {
				items: [],
				nextCursor: `expires.asc.invalid=.${requestId}`
			}).success
		).toBe(false);
	});

	it('rejects unsafe counts, sizes, and revisions from the backend', () => {
		const summary = {
			id: requestId,
			studentUserId: 12,
			studentUsername: 'student',
			studentName: null,
			participantPageUrl: null,
			title: 'Question',
			fileCount: 1,
			questionCount: 0,
			contentBytes: 3,
			createdAtMillis: 1,
			updatedAtMillis: 1,
			expiresAtMillis: 2
		};
		for (const invalid of [
			{ fileCount: CODE_QUESTION_MAX_FILES + 1 },
			{ questionCount: CODE_QUESTION_MAX_QUESTIONS + 1 },
			{ contentBytes: CODE_QUESTION_MAX_TOTAL_FILE_BYTES + 1 },
			{ updatedAtMillis: Number.MAX_SAFE_INTEGER + 1 }
		]) {
			expect(
				v.safeParse(codeQuestionListSchema, {
					items: [{ ...summary, ...invalid }],
					nextCursor: null
				}).success
			).toBe(false);
		}
		for (const file of [
			{ id: requestId, path: 'main.cpp', byteSize: CODE_QUESTION_MAX_FILE_BYTES + 1, lineCount: 1 },
			{ id: requestId, path: 'main.cpp', byteSize: 1, lineCount: CODE_QUESTION_MAX_LINES + 1 }
		]) {
			expect(
				v.safeParse(codeQuestionDetailSchema, {
					summary,
					files: [file],
					questions: [],
					editable: true
				}).success
			).toBe(false);
		}
		expect(
			v.safeParse(createdCodeQuestionSchema, {
				id: requestId,
				updatedAtMillis: Number.MAX_SAFE_INTEGER + 1
			}).success
		).toBe(false);
	});
});
