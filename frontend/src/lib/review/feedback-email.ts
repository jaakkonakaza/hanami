/** Wire contract of `previewFeedbackEmail` and `sendFeedbackEmail`. The server reads the document,
 *  its annotations and the submitted files from storage, so the client sends identifiers only. */

export type FeedbackEmailInput = {
	courseId: number;
	documentId: string;
	expectedUpdatedAtMillis: number;
};

/** A file the email needs whose submission could not be loaded. */
export type EmailFileFailure = { key: string; reason: string };

export type FeedbackEmailPreview =
	| { status: 'ready'; subject: string; html: string }
	| { status: 'conflict' }
	| { status: 'unavailable'; failures: EmailFileFailure[] };

export type FeedbackEmailDelivery =
	| { status: 'sent'; recipients: string[]; updatedAtMillis: number }
	| { status: 'conflict' }
	| { status: 'unavailable'; failures: EmailFileFailure[] }
	| { status: 'failed'; error: string };
