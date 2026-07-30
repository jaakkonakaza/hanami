import { describe, expect, it, vi } from 'vitest';
import { serverSanitizedHtml } from '$lib/html/sanitized-html';
import { EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
import { testCookies, testFetch, testRequestContext } from '$lib/server/test-fixtures';
import type { Course } from '$lib/course/model/course';
import { serializeDocument, type StoredDocument } from '$lib/documents/schema';
import { parseFileKey } from '$lib/submissions/model/file-ref';
import { ann, doc, helloBest, loadedFilesFor, week } from '$lib/review/test-fixtures';
import { EmailService, type EmailServiceDependencies } from './review-email-service.server';

const ctx = {
	fetch: testFetch(async () => new Response()),
	cookies: testCookies('session'),
	...testRequestContext()
};
const course: Course = {
	id: 42,
	slug: 'course',
	name: 'Course',
	languages: ['en'],
	highlightLanguages: [],
	role: 'TEACHER',
	available: true
};

const document: StoredDocument = serializeDocument(
	doc({
		title: '  Weekly feedback  ',
		blocks: [{ type: 'comment', id: 'Comment00001', content: '<p>Well done.</p>' }]
	})
);

const annotatedDocument: StoredDocument = serializeDocument(
	doc({
		title: 'Weekly feedback',
		blocks: [{ type: 'file', id: 'FileBlock001', ref: parseFileKey(helloBest) }],
		fileAnnotations: { [helloBest]: [ann('<p>Look here.</p>')] }
	})
);

function dependencies(overrides: Partial<EmailServiceDependencies> = {}): EmailServiceDependencies {
	return {
		request: vi.fn(() => ({ ctx, origin: 'https://hanami.example' })),
		getCourse: vi.fn(async () => ({ course, aplusUrl: 'https://plus.example' })),
		getSession: vi.fn(async () => ({
			me: {
				userId: 9,
				username: 'grader',
				fullName: 'Taylor TA',
				email: 'taylor@example.test'
			},
			preferences: EMPTY_USER_PREFERENCES
		})),
		findDocument: vi.fn(async () => ({ studentId: 7, updatedAtMillis: 10, document })),
		getCourseWeeks: vi.fn(async () => [week()]),
		loadFiles: vi.fn(async () => new Map()),
		renderMarkdown: vi.fn(async (markdown) => serverSanitizedHtml(`<p>${markdown}</p>`)),
		renderEmail: vi.fn(async () => '<div>Feedback</div>'),
		sendEmail: vi.fn(async () => ({
			sent: true as const,
			recipients: ['student@example.com'],
			updatedAtMillis: 20,
			conflict: false as const,
			error: null
		})),
		...overrides
	};
}

const input = { courseId: 42, documentId: 'feedback-1', expectedUpdatedAtMillis: 10 };

describe('EmailService', () => {
	it('renders a preview from the stored document with an owned review URL', async () => {
		const deps = dependencies();
		const service = new EmailService(deps);

		await expect(service.preview(input)).resolves.toEqual({
			status: 'ready',
			subject: 'Weekly feedback',
			html: '<div>Feedback</div>'
		});
		expect(deps.findDocument).toHaveBeenCalledWith(ctx, 42, 'feedback-1');
		expect(deps.renderEmail).toHaveBeenCalledWith(expect.anything(), {
			title: 'Weekly feedback',
			items: [{ type: 'comment', contentHtml: '<p>Well done.</p>' }],
			reviewUrl: 'https://hanami.example/course/feedbacks/feedback-1',
			graderName: 'Taylor TA',
			replyToEmail: 'taylor@example.test'
		});
	});

	it('mails the code it loaded from the submission, addressed to the stored student', async () => {
		const deps = dependencies({
			findDocument: vi.fn(async () => ({
				studentId: 7,
				updatedAtMillis: 10,
				document: annotatedDocument
			})),
			loadFiles: vi.fn(
				async () =>
					new Map(
						loadedFilesFor({ courseId: 42, ...parseFileKey(helloBest) }).map((file) => [
							file.key,
							file
						])
					)
			)
		});
		const service = new EmailService(deps);

		await expect(service.send(input)).resolves.toEqual({
			status: 'sent',
			recipients: ['student@example.com'],
			updatedAtMillis: 20
		});
		expect(deps.request).toHaveBeenCalledTimes(1);
		expect(deps.loadFiles).toHaveBeenCalledWith(ctx, course, 'https://plus.example', [
			parseFileKey(helloBest)
		]);
		expect(deps.sendEmail).toHaveBeenCalledWith(ctx, 42, '7', {
			subject: 'Weekly feedback',
			html: '<div>Feedback</div>',
			documentId: 'feedback-1',
			expectedUpdatedAtMillis: 10
		});
		const [, view] = vi.mocked(deps.renderEmail).mock.calls[0];
		expect(view.items[0]).toMatchObject({ type: 'file', filename: 'hello.py' });
	});

	it('reports a conflict instead of mailing a revision the caller has not seen', async () => {
		const deps = dependencies({
			findDocument: vi.fn(async () => ({ studentId: 7, updatedAtMillis: 11, document }))
		});
		const service = new EmailService(deps);

		await expect(service.preview(input)).resolves.toEqual({ status: 'conflict' });
		await expect(service.send(input)).resolves.toEqual({ status: 'conflict' });
		expect(deps.renderEmail).not.toHaveBeenCalled();
		expect(deps.sendEmail).not.toHaveBeenCalled();
	});

	it('reports a conflict when the document is gone', async () => {
		const deps = dependencies({ findDocument: vi.fn(async () => null) });

		await expect(new EmailService(deps).preview(input)).resolves.toEqual({ status: 'conflict' });
		expect(deps.renderEmail).not.toHaveBeenCalled();
	});

	it('never mails partial code when a submission fails to load', async () => {
		const deps = dependencies({
			findDocument: vi.fn(async () => ({
				studentId: 7,
				updatedAtMillis: 10,
				document: annotatedDocument
			}))
		});
		const service = new EmailService(deps);

		await expect(service.send(input)).resolves.toEqual({
			status: 'unavailable',
			failures: [{ key: helloBest, reason: 'load-failed' }]
		});
		expect(deps.sendEmail).not.toHaveBeenCalled();
	});

	it('rejects rendering when there is no authenticated session', async () => {
		const deps = dependencies({ getSession: vi.fn(async () => null) });
		const service = new EmailService(deps);

		await expect(service.preview(input)).rejects.toThrow('Authentication required');
		expect(deps.renderEmail).not.toHaveBeenCalled();
	});

	it('never delivers email when the session is missing', async () => {
		const deps = dependencies({ getSession: vi.fn(async () => null) });
		const service = new EmailService(deps);

		await expect(service.send(input)).rejects.toThrow('Authentication required');
		expect(deps.renderEmail).not.toHaveBeenCalled();
		expect(deps.sendEmail).not.toHaveBeenCalled();
	});
});
