import { getRequestEvent } from '$app/server';
import type { Session } from '$lib/auth/session';
import Feedback from '$lib/emails/Feedback.svelte';
import type { EmailItem, RenderedEmailItem } from '$lib/emails/types';
import { courseLang, getCourse, getCourseWeeks } from '$lib/course/course.server';
import type { Course } from '$lib/course/model/course';
import type { Week } from '$lib/course/model/progress';
import { renderEmail } from '$lib/emails/email-renderer.server';
import { getSession } from '$lib/auth/session.server';
import { renderStaticMarkdown } from '$lib/server/static-markdown';
import { requestContextFromEvent, type FetchContext } from '$lib/server/backend';
import { findDocument } from '$lib/documents/documents.server';
import type { StoredDocument } from '$lib/documents/schema';
import type { FileRef } from '$lib/submissions/model/file-ref';
import type { LoadedFile } from '$lib/review/review-files';
import { loadFilesByKey } from './review-files.server';
import { annotatedFileRefs, buildEmailContent } from './review-email-content.server';
import { sendReviewEmail } from './review-email-api.server';
import type {
	EmailFileFailure,
	FeedbackEmailDelivery,
	FeedbackEmailInput,
	FeedbackEmailPreview
} from '$lib/review/feedback-email';

type EmailRequest = {
	ctx: FetchContext;
	origin: string;
};

type FeedbackEmailView = {
	title: string;
	items: RenderedEmailItem[];
	reviewUrl: string;
	graderName: string;
	replyToEmail: string;
};

type DocumentRecord = {
	studentId: number;
	updatedAtMillis: number;
	document: StoredDocument;
};

export type EmailServiceDependencies = {
	request: () => EmailRequest;
	getCourse: (ctx: FetchContext, courseId: number) => Promise<{ course: Course; aplusUrl: string }>;
	getSession: (ctx: FetchContext) => Promise<Session | null>;
	findDocument: (
		ctx: FetchContext,
		courseId: number,
		documentId: string
	) => Promise<DocumentRecord | null>;
	getCourseWeeks: (ctx: FetchContext, courseId: number, lang: string) => Promise<Week[]>;
	loadFiles: (
		ctx: FetchContext,
		course: Course,
		aplusUrl: string,
		refs: readonly FileRef[]
	) => Promise<ReadonlyMap<string, LoadedFile>>;
	renderMarkdown: typeof renderStaticMarkdown;
	renderEmail: (component: typeof Feedback, props: FeedbackEmailView) => Promise<string>;
	sendEmail: typeof sendReviewEmail;
};

const dependencies: EmailServiceDependencies = {
	request: () => {
		const event = getRequestEvent();
		return { ctx: requestContextFromEvent(event), origin: event.url.origin };
	},
	getCourse,
	getSession,
	findDocument,
	getCourseWeeks,
	loadFiles: loadFilesByKey,
	renderMarkdown: renderStaticMarkdown,
	renderEmail,
	sendEmail: sendReviewEmail
};

type ComposedEmail =
	| { status: 'ready'; studentId: string; subject: string; html: string }
	| { status: 'conflict' }
	| { status: 'unavailable'; failures: EmailFileFailure[] };

export class EmailService {
	constructor(private readonly dependencies: EmailServiceDependencies) {}

	async preview(input: FeedbackEmailInput): Promise<FeedbackEmailPreview> {
		const composed = await this.compose(input, this.dependencies.request());
		return composed.status === 'ready'
			? { status: 'ready', subject: composed.subject, html: composed.html }
			: composed;
	}

	async send(input: FeedbackEmailInput): Promise<FeedbackEmailDelivery> {
		const request = this.dependencies.request();
		const composed = await this.compose(input, request);
		if (composed.status !== 'ready') return composed;
		const result = await this.dependencies.sendEmail(
			request.ctx,
			input.courseId,
			composed.studentId,
			{
				subject: composed.subject,
				html: composed.html,
				documentId: input.documentId,
				expectedUpdatedAtMillis: input.expectedUpdatedAtMillis
			}
		);
		if (result.conflict) return { status: 'conflict' };
		if (!result.sent) return { status: 'failed', error: result.error ?? '' };
		return {
			status: 'sent',
			recipients: result.recipients,
			updatedAtMillis: result.updatedAtMillis
		};
	}

	/**
	 * Reads the saved document rather than trusting the caller, so the mailed code is the student's
	 * own submission. The revision check makes a preview and the send that follows it render the
	 * same state.
	 */
	private async compose(input: FeedbackEmailInput, request: EmailRequest): Promise<ComposedEmail> {
		const [{ course, aplusUrl }, session, record] = await Promise.all([
			this.dependencies.getCourse(request.ctx, input.courseId),
			this.dependencies.getSession(request.ctx),
			this.dependencies.findDocument(request.ctx, input.courseId, input.documentId)
		]);
		if (!session) throw new Error('Authentication required');
		if (!record || record.updatedAtMillis !== input.expectedUpdatedAtMillis) {
			return { status: 'conflict' };
		}

		const lang = courseLang(course);
		const [weeks, files] = await Promise.all([
			this.dependencies.getCourseWeeks(request.ctx, course.id, lang),
			this.dependencies.loadFiles(request.ctx, course, aplusUrl, annotatedFileRefs(record.document))
		]);
		const { items, failures } = buildEmailContent({
			document: record.document,
			weeks,
			lang,
			files
		});
		if (failures.length > 0) return { status: 'unavailable', failures };

		const subject = record.document.title.trim() || 'Feedback';
		const html = await this.dependencies.renderEmail(Feedback, {
			title: subject,
			items: await this.renderItems(items),
			reviewUrl: `${request.origin}/${course.slug}/feedbacks/${input.documentId}`,
			graderName: session.me.fullName?.trim() || session.me.username,
			replyToEmail: session.me.email?.trim() ?? ''
		});
		return { status: 'ready', studentId: String(record.studentId), subject, html };
	}

	private async renderItems(items: EmailItem[]): Promise<RenderedEmailItem[]> {
		return await Promise.all(
			items.map(async (item) => {
				if (item.type === 'comment') {
					return {
						type: 'comment' as const,
						contentHtml: await this.dependencies.renderMarkdown(item.contentMarkdown, 'email')
					};
				}
				return {
					...item,
					annotations: await Promise.all(
						item.annotations.map(async ({ contentMarkdown, ...annotation }) => ({
							...annotation,
							contentHtml: await this.dependencies.renderMarkdown(contentMarkdown, 'email')
						}))
					)
				};
			})
		);
	}
}

export const emailService = new EmailService(dependencies);
