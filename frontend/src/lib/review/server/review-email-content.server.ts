import {
	compareAnnotationPosition,
	contentMarkdown,
	isEmptyAnnotation,
	isStaffOnly,
	regionOf,
	startLine,
	tone,
	type Annotation
} from '$lib/annotations/annotations';
import type { StoredDocument } from '$lib/documents/schema';
import type { EmailItem } from '$lib/emails/types';
import { staticCodeForRegion } from '$lib/static-code/build';
import type { Assignment, Week } from '$lib/course/model/progress';
import { fileKey, type FileRef } from '$lib/submissions/model/file-ref';
import type { LoadedFile } from '$lib/review/review-files';
import type { EmailFileFailure } from '$lib/review/feedback-email';

export type EmailContent = { items: EmailItem[]; failures: EmailFileFailure[] };

/** Files the email needs, in document order, one entry per annotated file block. */
export function annotatedFileRefs(document: StoredDocument): FileRef[] {
	const refs = new Map<string, FileRef>();
	for (const block of document.blocks) {
		if (block.type !== 'file') continue;
		const key = fileKey(block.ref);
		if (visibleAnnotations(document, key).length > 0) refs.set(key, block.ref);
	}
	return [...refs.values()];
}

export function buildEmailContent(context: {
	document: StoredDocument;
	weeks: Week[];
	lang: string;
	files: ReadonlyMap<string, LoadedFile>;
}): EmailContent {
	const failures: EmailFileFailure[] = [];
	const items: EmailItem[] = [];
	for (const block of context.document.blocks) {
		if (block.type === 'comment') {
			if (!block.staffOnly) items.push({ type: 'comment', contentMarkdown: block.content });
			continue;
		}
		const key = fileKey(block.ref);
		const annotations = visibleAnnotations(context.document, key);
		if (annotations.length === 0) continue;
		const file = context.files.get(key);
		if (!file) {
			failures.push({ key, reason: 'load-failed' });
			continue;
		}
		const assignment = assignmentFor(context.weeks, block.ref);
		items.push({
			type: 'file',
			filename: block.ref.filename,
			...(assignment ? { assignmentName: localizedName(assignment, context.lang) } : {}),
			annotations: annotations.map((annotation) => ({
				line: startLine(annotation),
				code: staticCodeForRegion(file.code, regionOf(annotation)),
				contentMarkdown: contentMarkdown(annotation),
				tone: tone(annotation)
			}))
		});
	}
	return { items, failures };
}

function visibleAnnotations(document: StoredDocument, key: string): Annotation[] {
	return (document.fileAnnotations[key] ?? [])
		.filter((annotation) => !isStaffOnly(annotation) && !isEmptyAnnotation(annotation))
		.toSorted(compareAnnotationPosition);
}

function assignmentFor(weeks: Week[], ref: FileRef): Assignment | undefined {
	return weeks
		.find((week) => week.id === ref.weekId)
		?.assignments.find((assignment) => assignment.id === ref.exerciseId);
}

function localizedName(assignment: Assignment, lang: string): string {
	return assignment.name[lang] ?? assignment.name.en ?? Object.values(assignment.name)[0] ?? '';
}
