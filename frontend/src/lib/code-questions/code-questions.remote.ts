import * as v from 'valibot';
import { command, form, query } from '$app/server';
import { invalid, redirect } from '@sveltejs/kit';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { m } from '$lib/paraglide/messages';
import {
	addCodeQuestionFilesSchema,
	codeQuestionCursorSchema,
	codeQuestionIdSchema,
	createCodeQuestionSchema,
	deleteCodeQuestionFileSchema,
	updateCodeQuestionSchema
} from './schema';
import { CODE_QUESTION_MAX_SEARCH_CHARS } from './constants';
import { BackendRequestError, codeQuestionService } from './server/code-question-service.server';

function isCodeQuestionConflict(error: unknown): error is BackendRequestError {
	return (
		error instanceof BackendRequestError &&
		(error.status === 412 ||
			(error.status === 409 &&
				(error.body.code === 'revision_conflict' || error.body.code === 'stale_course')))
	);
}

function codeQuestionConflictReason(error: BackendRequestError): 'course' | 'request' {
	return error.body.code === 'stale_course' ? 'course' : 'request';
}

export const createCodeQuestion = form(createCodeQuestionSchema, async (input) => {
	const retentionDays = {
		'1': 1,
		'7': 7,
		'30': 30,
		'90': 90,
		'180': 180
	} as const;
	const created = await codeQuestionService
		.create({
			...input,
			retentionDays: retentionDays[input.retentionDays]
		})
		.catch((error: unknown) => {
			if (isCodeQuestionConflict(error)) invalid(m.code_questions_course_changed());
			if (error instanceof BackendRequestError) invalid(m.code_questions_upload_failed());
			throw error;
		});
	redirect(303, `/${encodeURIComponent(input.courseSlug)}/code-questions/${created.id}`);
});

export const loadCodeQuestionFile = query(
	v.object({
		courseId: positiveSafeIntegerSchema,
		requestId: codeQuestionIdSchema,
		fileId: codeQuestionIdSchema
	}),
	(input) => codeQuestionService.file(input)
);

export const loadCodeQuestionPage = query(
	v.object({
		courseId: positiveSafeIntegerSchema,
		cursor: v.optional(codeQuestionCursorSchema),
		search: v.optional(v.pipe(v.string(), v.maxLength(CODE_QUESTION_MAX_SEARCH_CHARS)), ''),
		sort: v.picklist(['question', 'files', 'questions', 'expires']),
		direction: v.picklist(['asc', 'desc'])
	}),
	(input) => codeQuestionService.listPage(input)
);

export const updateCodeQuestion = command(updateCodeQuestionSchema, async (input) => {
	try {
		const result = await codeQuestionService.update(input);
		return { status: 'saved' as const, updatedAtMillis: result.updatedAtMillis };
	} catch (error) {
		if (isCodeQuestionConflict(error)) {
			return { status: 'conflict' as const };
		}
		throw error;
	}
});

export const addCodeQuestionFiles = form(addCodeQuestionFilesSchema, async (input) => {
	try {
		const changed = await codeQuestionService.addFiles(input);
		return { status: 'saved' as const, ...changed };
	} catch (error) {
		if (isCodeQuestionConflict(error)) {
			return { status: 'conflict' as const };
		}
		if (error instanceof BackendRequestError) invalid(m.code_questions_upload_failed());
		throw error;
	}
});

export const deleteCodeQuestionFile = command(deleteCodeQuestionFileSchema, async (input) => {
	try {
		const changed = await codeQuestionService.deleteFile(input);
		return { status: 'saved' as const, ...changed };
	} catch (error) {
		if (isCodeQuestionConflict(error)) {
			return { status: 'conflict' as const };
		}
		throw error;
	}
});

export const deleteCodeQuestion = command(
	v.object({
		courseId: positiveSafeIntegerSchema,
		requestId: codeQuestionIdSchema,
		expectedUpdatedAtMillis: positiveSafeIntegerSchema
	}),
	async (input) => {
		try {
			await codeQuestionService.delete(
				input.courseId,
				input.requestId,
				input.expectedUpdatedAtMillis
			);
			return { status: 'deleted' as const };
		} catch (error) {
			if (isCodeQuestionConflict(error)) {
				return {
					status: 'conflict' as const,
					reason: codeQuestionConflictReason(error)
				};
			}
			throw error;
		}
	}
);
