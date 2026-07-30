import type { AnnotationTone } from '$lib/annotations/models';
import type { StaticCodeBlock } from '$lib/static-code/model';
import type { SanitizedHtml } from '$lib/html/sanitized-html';

type EmailFileAnnotation = {
	line: number;
	code: StaticCodeBlock;
	contentMarkdown: string;
	tone: AnnotationTone;
};

export type EmailItem =
	| { type: 'comment'; contentMarkdown: string }
	| {
			type: 'file';
			filename: string;
			assignmentName?: string;
			annotations: EmailFileAnnotation[];
	  };

export type RenderedEmailItem =
	| { type: 'comment'; contentHtml: SanitizedHtml }
	| {
			type: 'file';
			filename: string;
			assignmentName?: string;
			annotations: Array<
				Omit<EmailFileAnnotation, 'contentMarkdown'> & { contentHtml: SanitizedHtml }
			>;
	  };
