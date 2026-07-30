import * as v from 'valibot';
import {
	annotationSchema,
	isEmptyHtml,
	type Annotation,
	type SourceExcerpt
} from '$lib/annotations/annotations';
import {
	RULE_ANNOTATION,
	RULE_COMMENT,
	SARIF_PROPERTY_STAFF_ONLY,
	annotationFromSarifResult,
	annotationToSarifResult,
	commentIdFromSarifResult,
	commentToResult,
	messageFromSarifResult,
	sarifLog,
	type HanamiSarifLog,
	type SarifLog
} from '$lib/annotations/sarif';
import {
	DOCUMENT_TITLE_MAX_CHARS,
	MAX_DOCUMENT_COMMENT_COUNT
} from '$lib/documents/document-limits';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';
import { fileKey, parseFileKey, type FileRef } from '$lib/submissions/model/file-ref';
import { canonicalFileKeySchema } from '$lib/submissions/model/file-ref-schema';
import { deterministicGeneratedId, generatedIdSchema } from '$lib/utils/generated-id';
import { htmlToMarkdown, markdownToHtml } from '$lib/utils/markdown';

export type { Annotation };
export { isEmptyHtml };
export const STORED_ENCODING = 'hanami-markdown';

const documentTitleSchema = v.pipe(v.string(), v.maxLength(DOCUMENT_TITLE_MAX_CHARS));

const fileRefSchema = v.pipe(
	v.strictObject({
		weekId: positiveSafeIntegerSchema,
		module: v.string(),
		filename: v.string(),
		exerciseId: positiveSafeIntegerSchema,
		submissionId: positiveSafeIntegerSchema
	}),
	v.check((ref) => {
		try {
			fileKey(ref);
			return true;
		} catch {
			return false;
		}
	}, 'File reference is invalid')
);

const fileBlockSchema = v.strictObject({
	type: v.literal('file'),
	id: generatedIdSchema,
	ref: fileRefSchema
});

const commentBlockSchema = v.strictObject({
	type: v.literal('comment'),
	id: generatedIdSchema,
	content: v.string(),
	staffOnly: v.optional(v.boolean()),
	authorUserId: v.nullish(positiveSafeIntegerSchema)
});

const blockSchema = v.variant('type', [fileBlockSchema, commentBlockSchema]);
const fileAnnotationsSchema = v.record(canonicalFileKeySchema, v.array(annotationSchema));
const commentBlockDraftSchema = v.strictObject({
	type: v.literal('comment'),
	id: generatedIdSchema,
	content: v.string(),
	staffOnly: v.optional(v.boolean())
});
const studentCommentBlockSchema = v.strictObject({
	type: v.literal('comment'),
	id: generatedIdSchema,
	content: v.string()
});
const annotationDraftSchema = v.omit(annotationSchema, ['authorUserId']);
const studentAnnotationSchema = v.omit(annotationSchema, ['staffOnly', 'authorUserId']);
const blockDraftSchema = v.variant('type', [fileBlockSchema, commentBlockDraftSchema]);
const studentBlockSchema = v.variant('type', [fileBlockSchema, studentCommentBlockSchema]);
const fileAnnotationDraftsSchema = v.record(canonicalFileKeySchema, v.array(annotationDraftSchema));
const studentFileAnnotationsSchema = v.record(
	canonicalFileKeySchema,
	v.array(studentAnnotationSchema)
);

const documentFieldsSchema = v.strictObject({
	studentId: v.string(),
	title: documentTitleSchema,
	sharedWithStudent: v.optional(v.boolean()),
	blocks: v.array(blockSchema),
	fileAnnotations: fileAnnotationsSchema
});

type IdentityDocument = {
	blocks: Array<{ id: string; type: 'file'; ref: FileRef } | { id: string; type: 'comment' }>;
	fileAnnotations: Record<string, Array<{ id: string }>>;
};

function hasUniqueIdentities(document: IdentityDocument): boolean {
	const ids = [
		...document.blocks.map((block) => block.id),
		...Object.values(document.fileAnnotations)
			.flat()
			.map((annotation) => annotation.id)
	];
	if (new Set(ids).size !== ids.length) return false;
	const fileKeys = document.blocks
		.filter((block) => block.type === 'file')
		.map((block) => fileKey(block.ref));
	if (new Set(fileKeys).size !== fileKeys.length) return false;
	return true;
}

function isWithinContentLimit(document: IdentityDocument): boolean {
	const commentCount = document.blocks.filter((block) => block.type === 'comment').length;
	const annotationCount = Object.values(document.fileAnnotations).reduce(
		(total, annotations) => total + annotations.length,
		0
	);
	return commentCount + annotationCount <= MAX_DOCUMENT_COMMENT_COUNT;
}

export const documentSchema = v.pipe(
	documentFieldsSchema,
	v.check(
		(document: v.InferOutput<typeof documentFieldsSchema>) => hasUniqueIdentities(document),
		'Document identities and annotation file keys must be valid'
	),
	v.check(
		(document) => isWithinContentLimit(document),
		`Document must not contain more than ${MAX_DOCUMENT_COMMENT_COUNT} comments and annotations`
	)
);

const storedDocumentFieldsSchema = v.strictObject({
	encoding: v.literal(STORED_ENCODING),
	studentId: v.string(),
	title: documentTitleSchema,
	sharedWithStudent: v.optional(v.boolean()),
	blocks: v.array(blockSchema),
	fileAnnotations: fileAnnotationsSchema
});

export const storedDocumentSchema = v.pipe(
	storedDocumentFieldsSchema,
	v.check(
		(document: v.InferOutput<typeof storedDocumentFieldsSchema>) => hasUniqueIdentities(document),
		'Document identities and annotation file keys must be valid'
	),
	v.check(
		(document) => isWithinContentLimit(document),
		`Document must not contain more than ${MAX_DOCUMENT_COMMENT_COUNT} comments and annotations`
	)
);

export type FileBlock = v.InferOutput<typeof fileBlockSchema>;
export type CommentBlock = v.InferOutput<typeof commentBlockSchema>;
export type Block = v.InferOutput<typeof blockSchema>;
export type Document = v.InferOutput<typeof documentSchema>;
export type StoredDocument = v.InferOutput<typeof storedDocumentSchema>;

const storedDocumentDraftSchema = v.strictObject({
	encoding: v.literal(STORED_ENCODING),
	studentId: v.string(),
	title: documentTitleSchema,
	sharedWithStudent: v.optional(v.boolean()),
	blocks: v.array(blockDraftSchema),
	fileAnnotations: fileAnnotationDraftsSchema
});

export type StoredDocumentDraft = v.InferOutput<typeof storedDocumentDraftSchema>;

export const studentStoredDocumentSchema = v.pipe(
	v.strictObject({
		encoding: v.literal(STORED_ENCODING),
		studentId: v.string(),
		title: documentTitleSchema,
		sharedWithStudent: v.boolean(),
		blocks: v.array(studentBlockSchema),
		fileAnnotations: studentFileAnnotationsSchema
	}),
	v.check(
		(document) => hasUniqueIdentities(document),
		'Document identities and annotation file keys must be valid'
	),
	v.check(
		(document) => isWithinContentLimit(document),
		`Document must not contain more than ${MAX_DOCUMENT_COMMENT_COUNT} comments and annotations`
	)
);

export type StudentStoredDocument = v.InferOutput<typeof studentStoredDocumentSchema>;

export function storedDocumentFromStudent(document: StudentStoredDocument): StoredDocument {
	return v.parse(storedDocumentSchema, {
		...document,
		fileAnnotations: Object.fromEntries(
			Object.entries(document.fileAnnotations).map(([key, annotations]) => [
				key,
				annotations.map((annotation) => ({ ...annotation, staffOnly: false }))
			])
		)
	});
}

export function documentDraft(stored: StoredDocument): StoredDocumentDraft {
	return v.parse(storedDocumentDraftSchema, {
		...stored,
		blocks: stored.blocks.map((block) => {
			if (block.type === 'file') return block;
			const { authorUserId: _authorUserId, ...draft } = block;
			return draft;
		}),
		fileAnnotations: Object.fromEntries(
			Object.entries(stored.fileAnnotations).map(([key, annotations]) => [
				key,
				annotations.map((annotation) => {
					const { authorUserId: _authorUserId, ...draft } = annotation;
					return draft;
				})
			])
		)
	});
}

function importedId(preferred: string, seed: string, usedIds: Set<string>): string {
	let id = preferred;
	let attempt = 0;
	while (usedIds.has(id)) {
		id = deterministicGeneratedId(`${seed}:${attempt}`);
		attempt += 1;
	}
	usedIds.add(id);
	return id;
}

export function serializeDocument(doc: Document): StoredDocument {
	const document = v.parse(documentSchema, doc);
	const stored: StoredDocument = {
		encoding: STORED_ENCODING,
		studentId: document.studentId,
		title: document.title,
		blocks: document.blocks.map((block) =>
			block.type === 'comment'
				? {
						...block,
						content: isEmptyHtml(block.content) ? '' : htmlToMarkdown(block.content)
					}
				: block
		),
		fileAnnotations: document.fileAnnotations
	};
	if (document.sharedWithStudent !== undefined)
		stored.sharedWithStudent = document.sharedWithStudent;
	return v.parse(storedDocumentSchema, stored);
}

export function deserializeDocument(doc: StoredDocument): Document {
	const stored = v.parse(storedDocumentSchema, doc);
	const decoded: Document = {
		studentId: stored.studentId,
		title: stored.title,
		blocks: stored.blocks.map((block) =>
			block.type === 'comment'
				? {
						...block,
						content: block.content === '' ? '' : markdownToHtml(block.content)
					}
				: block
		),
		fileAnnotations: stored.fileAnnotations
	};
	if (stored.sharedWithStudent !== undefined) decoded.sharedWithStudent = stored.sharedWithStudent;
	return decoded;
}

export function exportSarifLog(
	stored: StoredDocument,
	automationId: string,
	sourceExcerpts: Readonly<Record<string, SourceExcerpt>> = {}
): SarifLog {
	const results: Array<ReturnType<typeof annotationToSarifResult>> = [];
	const covered = new Set<string>();
	for (const block of stored.blocks) {
		if (block.type === 'comment') {
			if (block.content.trim() === '') continue;
			results.push(
				commentToResult(block.content, {
					id: block.id,
					staffOnly: block.staffOnly
				})
			);
			continue;
		}

		const key = fileKey(block.ref);
		covered.add(key);
		for (const annotation of stored.fileAnnotations[key] ?? []) {
			if (annotation.markdown.trim() === '') continue;
			results.push(annotationToSarifResult(key, annotation, sourceExcerpts[annotation.id]));
		}
	}
	for (const [key, annotations] of Object.entries(stored.fileAnnotations)) {
		if (covered.has(key)) continue;
		for (const annotation of annotations) {
			if (annotation.markdown.trim() === '') continue;
			results.push(annotationToSarifResult(key, annotation, sourceExcerpts[annotation.id]));
		}
	}
	return sarifLog({
		automationId,
		title: stored.title,
		sharedWithStudent: stored.sharedWithStudent,
		results
	});
}

export type SarifDocumentImport = {
	document: Document;
	sourceExcerpts: Record<string, SourceExcerpt>;
};

export function importDocumentFromSarifLog(
	studentId: string,
	log: HanamiSarifLog
): SarifDocumentImport {
	const blocks: Block[] = [];
	const fileAnnotations: Record<string, Annotation[]> = {};
	const sourceExcerpts: Record<string, SourceExcerpt> = {};
	const fileBlocks = new Set<string>();
	const contentIds = new Set<string>();

	for (const [resultIndex, result] of log.runs[0].results.entries()) {
		if (result.ruleId === RULE_COMMENT) {
			const commentId = commentIdFromSarifResult(result);
			if (commentId === null) throw new TypeError('SARIF comment is missing a stable identity');
			const content = messageFromSarifResult(result);
			if (content === null) throw new TypeError('SARIF comment has an invalid message');
			const id = importedId(commentId, `comment:${resultIndex}:${commentId}`, contentIds);
			const block: CommentBlock = {
				type: 'comment',
				id,
				content
			};
			if (result.properties?.[SARIF_PROPERTY_STAFF_ONLY] === true) block.staffOnly = true;
			blocks.push(block);
			continue;
		}
		if (result.ruleId !== RULE_ANNOTATION) continue;

		const imported = annotationFromSarifResult(result);
		if (!imported) continue;
		const annotation = imported.annotation;
		annotation.id = importedId(
			annotation.id,
			`annotation:${resultIndex}:${annotation.id}`,
			contentIds
		);
		if (imported.excerpt) sourceExcerpts[annotation.id] = imported.excerpt;
		(fileAnnotations[imported.fileId] ??= []).push(annotation);
		if (!fileBlocks.has(imported.fileId)) {
			const id = importedId(
				deterministicGeneratedId(`file:${imported.fileId}`),
				`file:${imported.fileId}`,
				contentIds
			);
			blocks.push({
				type: 'file',
				id,
				ref: parseFileKey(imported.fileId)
			});
			fileBlocks.add(imported.fileId);
		}
	}

	const run = log.runs[0];
	const stored: StoredDocument = {
		encoding: STORED_ENCODING,
		studentId,
		title: run.properties.title,
		sharedWithStudent: run.properties.sharedWithStudent,
		blocks,
		fileAnnotations
	};
	return {
		document: deserializeDocument(stored),
		sourceExcerpts
	};
}
