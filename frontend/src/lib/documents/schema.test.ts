import { describe, expect, it } from 'vitest';
import * as v from 'valibot';
import { newAnnotation, type SourceExcerpt } from '$lib/annotations/annotations';
import {
	ANNOTATION_FINGERPRINT,
	RULE_ANNOTATION,
	RULE_COMMENT,
	SARIF_PROPERTY_CATEGORY_ID,
	SARIF_PROPERTY_STAFF_ONLY,
	SARIF_PROPERTY_TONE,
	sarifLogSchema
} from '$lib/annotations/sarif';
import {
	STORED_ENCODING,
	deserializeDocument,
	documentDraft,
	importDocumentFromSarifLog,
	documentSchema,
	exportSarifLog,
	serializeDocument,
	storedDocumentSchema,
	type CommentBlock,
	type Document
} from './schema';
import { DOCUMENT_TITLE_MAX_CHARS, MAX_DOCUMENT_COMMENT_COUNT } from './document-limits';

const FILE_KEY = '1/m/f.py@10:20';
const FILE_REF = {
	weekId: 1,
	module: 'm',
	filename: 'f.py',
	exerciseId: 10,
	submissionId: 20
};

const inMemory = (): Document => ({
	studentId: '123',
	title: 'Week 1',
	sharedWithStudent: true,
	blocks: [
		{
			type: 'comment',
			id: 'Comment00001',
			content: '<p>Great <strong>work</strong> here.</p>',
			authorUserId: 41
		},
		{
			type: 'comment',
			id: 'Comment00002',
			content: '<p>secret</p>',
			staffOnly: true
		},
		{ type: 'file', id: 'FileBlock001', ref: FILE_REF }
	],
	fileAnnotations: {
		[FILE_KEY]: [
			newAnnotation(
				{ startLine: 3, startColumn: 5, endLine: 3, endColumn: 10 },
				{
					id: 'Annotate0001',
					contentHtml: '<p>Use a <code>helper</code>.</p>',
					categoryId: 'Category0001',
					tone: 'good',
					authorUserId: 42
				}
			),
			newAnnotation(
				{ startLine: 5, startColumn: 1, endLine: 5, endColumn: 3 },
				{
					id: 'Annotate0002',
					contentHtml: '<p>staff note</p>',
					staffOnly: true
				}
			)
		]
	}
});

describe('native document persistence', () => {
	it('stores Markdown comments and native annotations', () => {
		const stored = serializeDocument(inMemory());
		expect(stored.encoding).toBe('hanami-markdown');
		expect(STORED_ENCODING).toBe('hanami-markdown');
		expect((stored.blocks[0] as CommentBlock).content).toBe('Great **work** here.');
		expect(stored.fileAnnotations[FILE_KEY][0]).toEqual({
			id: 'Annotate0001',
			region: { startLine: 3, startColumn: 5, endLine: 3, endColumn: 10 },
			markdown: 'Use a `helper`.',
			tone: 'good',
			staffOnly: false,
			categoryId: 'Category0001',
			authorUserId: 42
		});
		expect(JSON.stringify(stored)).not.toMatch(/ruleId|locations|fingerprints|properties/);
	});

	it('round-trips representable editor content', () => {
		expect(deserializeDocument(serializeDocument(inMemory()))).toEqual(inMemory());
	});

	it('strips server-owned authors from create and update drafts', () => {
		const draft = documentDraft(serializeDocument(inMemory()));
		expect(draft.blocks[0]).not.toHaveProperty('authorUserId');
		expect(draft.fileAnnotations[FILE_KEY][0]).not.toHaveProperty('authorUserId');
		expect(JSON.stringify(draft)).not.toContain('authorUserId');
	});

	it('rejects duplicate identities at persistence boundaries', () => {
		const document = inMemory();
		document.blocks.push({ ...document.blocks[0] });
		expect(v.safeParse(documentSchema, document).success).toBe(false);

		const stored = serializeDocument(inMemory());
		stored.fileAnnotations[FILE_KEY].push(structuredClone(stored.fileAnnotations[FILE_KEY][0]));
		expect(v.safeParse(storedDocumentSchema, stored).success).toBe(false);
		expect(() => deserializeDocument(stored)).toThrow();
	});

	it('permits detached annotation groups as recoverable review state', () => {
		const document = inMemory();
		document.blocks = document.blocks.filter((block) => block.type !== 'file');
		expect(v.safeParse(documentSchema, document).success).toBe(true);
		expect(serializeDocument(document).fileAnnotations[FILE_KEY]).toHaveLength(2);
	});

	it('rejects derived file line counts', () => {
		const document = inMemory() as Document & {
			blocks: Array<Document['blocks'][number] & { lineCount?: number }>;
		};
		document.blocks[2].lineCount = 42;
		expect(v.safeParse(documentSchema, document).success).toBe(false);
	});

	it('enforces the title limit at the storage boundary', () => {
		expect(
			v.safeParse(documentSchema, {
				...inMemory(),
				title: 'x'.repeat(DOCUMENT_TITLE_MAX_CHARS)
			}).success
		).toBe(true);
		expect(
			v.safeParse(documentSchema, {
				...inMemory(),
				title: 'x'.repeat(DOCUMENT_TITLE_MAX_CHARS + 1)
			}).success
		).toBe(false);
	});

	it('bounds the combined number of comments and annotations', () => {
		const document = inMemory();
		const existingCount =
			document.blocks.filter((block) => block.type === 'comment').length +
			Object.values(document.fileAnnotations).flat().length;
		for (let index = existingCount; index < MAX_DOCUMENT_COMMENT_COUNT; index += 1) {
			document.blocks.push({
				type: 'comment',
				id: `L${index.toString().padStart(11, '0')}`,
				content: ''
			});
		}
		expect(v.safeParse(documentSchema, document).success).toBe(true);
		document.blocks.push({
			type: 'comment',
			id: 'LimitOver001',
			content: ''
		});
		expect(v.safeParse(documentSchema, document).success).toBe(false);
	});
});

describe('SARIF document adapter', () => {
	const validated = (value: unknown) => v.parse(sarifLogSchema, JSON.parse(JSON.stringify(value)));

	it('exports block order without redundant ordering or private properties', () => {
		const log = exportSarifLog(serializeDocument(inMemory()), 'course/1/student/123/document/7');
		const run = validated(log).runs[0];
		expect(run.results.map((result) => result.ruleId)).toEqual([
			RULE_COMMENT,
			RULE_COMMENT,
			RULE_ANNOTATION,
			RULE_ANNOTATION
		]);
		expect(run.results[2]).toMatchObject({
			kind: 'review',
			level: 'none',
			fingerprints: { [ANNOTATION_FINGERPRINT]: 'Annotate0001' },
			properties: {
				[SARIF_PROPERTY_CATEGORY_ID]: 'Category0001',
				[SARIF_PROPERTY_TONE]: 'good'
			}
		});
		expect(run.results[3].properties?.[SARIF_PROPERTY_STAFF_ONLY]).toBe(true);
		expect(JSON.stringify(log)).not.toContain('authorUserId');
	});

	it('replaces a document using result order and typed namespaced metadata', () => {
		const log = validated(exportSarifLog(serializeDocument(inMemory()), 'a'));
		log.runs[0].properties.title = 'Edited title';
		const result = log.runs[0].results.find((candidate) => candidate.ruleId === RULE_ANNOTATION)!;
		result.properties = {
			...result.properties,
			[SARIF_PROPERTY_CATEGORY_ID]: 'Category0002',
			[SARIF_PROPERTY_TONE]: 'info',
			[SARIF_PROPERTY_STAFF_ONLY]: true,
			authorUserId: 999
		};

		const { document } = importDocumentFromSarifLog('123', log);
		expect(document.title).toBe('Edited title');
		expect(document.blocks.map((block) => block.type)).toEqual(['comment', 'comment', 'file']);
		expect(document.fileAnnotations[FILE_KEY][0]).toMatchObject({
			id: 'Annotate0001',
			categoryId: 'Category0002',
			tone: 'info',
			staffOnly: true
		});
		expect(JSON.stringify(document)).not.toContain('authorUserId');
	});

	it('normalizes duplicate interchange identities at import only', () => {
		const log = validated(exportSarifLog(serializeDocument(inMemory()), 'a'));
		const comment = log.runs[0].results.find((result) => result.ruleId === RULE_COMMENT)!;
		const annotation = log.runs[0].results.find((result) => result.ruleId === RULE_ANNOTATION)!;
		log.runs[0].results.push(structuredClone(comment), structuredClone(annotation));

		const { document } = importDocumentFromSarifLog('123', log);
		expect(importDocumentFromSarifLog('123', log).document).toEqual(document);
		const blockIds = document.blocks.map((block) => block.id);
		const annotationIds = document.fileAnnotations[FILE_KEY].map((item) => item.id);
		expect(new Set(blockIds).size).toBe(blockIds.length);
		expect(new Set(annotationIds).size).toBe(annotationIds.length);
		expect(v.safeParse(documentSchema, document).success).toBe(true);
	});

	it('resolves SARIF message arguments before storing native comments', () => {
		const log = validated(exportSarifLog(serializeDocument(inMemory()), 'a'));
		const comment = log.runs[0].results.find((result) => result.ruleId === RULE_COMMENT)!;
		comment.message = {
			text: 'Hello {0} and {{team}}',
			arguments: ['world']
		};

		const imported = importDocumentFromSarifLog('123', log);
		expect(imported.document.blocks[0]).toMatchObject({
			type: 'comment',
			content: '<p>Hello world and {team}</p>'
		});
		const exported = exportSarifLog(serializeDocument(imported.document), 'a');
		expect(exported.runs[0].results[0].message.text).toBe('Hello world and {{team}}');
	});

	it('exports detached annotations after outlined blocks and restores their file block', () => {
		const document = inMemory();
		document.blocks = document.blocks.filter((block) => block.type !== 'file');
		const log = validated(exportSarifLog(serializeDocument(document), 'a'));
		expect(log.runs[0].results.slice(-2).every((result) => result.ruleId === RULE_ANNOTATION)).toBe(
			true
		);

		const { document: restored } = importDocumentFromSarifLog('123', log);
		expect(restored.blocks.some((block) => block.type === 'file')).toBe(true);
		expect(restored.fileAnnotations[FILE_KEY]).toHaveLength(2);
	});

	it('round-trips source excerpts separately from the native document', () => {
		const sourceExcerpt: SourceExcerpt = {
			firstLine: 2,
			text: 'before\n    helper()\nafter',
			sourceLanguage: 'python',
			truncatedAfter: true
		};
		const log = validated(
			exportSarifLog(serializeDocument(inMemory()), 'a', {
				Annotate0001: sourceExcerpt
			})
		);

		const imported = importDocumentFromSarifLog('123', log);
		expect(imported.sourceExcerpts).toEqual({ Annotate0001: sourceExcerpt });
		expect(imported.document.fileAnnotations[FILE_KEY][0]).toMatchObject({
			id: 'Annotate0001',
			region: { startLine: 3, startColumn: 5, endLine: 3, endColumn: 10 }
		});
		expect(JSON.stringify(imported.document)).not.toContain('sourceExcerpt');
	});
});
