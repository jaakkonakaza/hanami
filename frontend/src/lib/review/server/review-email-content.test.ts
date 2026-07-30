import { describe, expect, it } from 'vitest';
import { newAnnotation } from '$lib/annotations/annotations';
import { serializeDocument, type Document, type StoredDocument } from '$lib/documents/schema';
import { fileKey, parseFileKey } from '$lib/submissions/model/file-ref';
import type { LoadedFile } from '$lib/review/review-files';
import { ann, doc, helloBest, helloOld, loadedFilesFor, week } from '$lib/review/test-fixtures';
import { annotatedFileRefs, buildEmailContent } from './review-email-content.server';

const stored = (over: Partial<Document> = {}): StoredDocument => serializeDocument(doc(over));

const filesFor = (...keys: string[]): ReadonlyMap<string, LoadedFile> => {
	const loaded = new Map<string, LoadedFile>();
	for (const key of keys) {
		for (const file of loadedFilesFor({ courseId: 7, ...parseFileKey(key) })) {
			if (keys.includes(file.key)) loaded.set(file.key, file);
		}
	}
	return loaded;
};

const content = (document: StoredDocument, files: ReadonlyMap<string, LoadedFile>) =>
	buildEmailContent({ document, weeks: [week()], lang: 'en', files });

describe('buildEmailContent', () => {
	it("orders a file's annotations by their source position and includes their tones", () => {
		const later = newAnnotation(
			{ startLine: 1, startColumn: 9, endLine: 1, endColumn: 12 },
			{ id: 'LaterAnnot01', contentHtml: '<p>Later</p>', tone: 'improve' }
		);
		const earlier = newAnnotation(
			{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 5 },
			{ id: 'EarlierNote1', contentHtml: '<p>Earlier</p>', tone: 'good' }
		);
		const document = stored({
			blocks: [{ type: 'file', id: 'FileBlock001', ref: parseFileKey(helloBest) }],
			fileAnnotations: { [helloBest]: [later, earlier] }
		});

		const file = content(document, filesFor(helloBest)).items[0];
		expect(file.type).toBe('file');
		if (file.type !== 'file') return;
		expect(
			file.annotations.map(({ contentMarkdown, tone }) => ({ contentMarkdown, tone }))
		).toEqual([
			{ contentMarkdown: 'Earlier', tone: 'good' },
			{ contentMarkdown: 'Later', tone: 'improve' }
		]);
	});

	it('builds items from blocks in order, filtering staff-only and empty content', () => {
		const document = stored({
			blocks: [
				{ type: 'comment', id: 'Comment00001', content: '<p>secret</p>', staffOnly: true },
				{ type: 'comment', id: 'Comment00002', content: '<p>public</p>' },
				{ type: 'file', id: 'FileBlock001', ref: parseFileKey(helloBest) },
				{ type: 'file', id: 'FileBlock002', ref: parseFileKey(helloOld) },
				{ type: 'file', id: 'FileBlock003', ref: parseFileKey('1/exercise2/util.py@102:6001') }
			],
			fileAnnotations: {
				[helloBest]: [ann('<p>staff</p>', { staffOnly: true }), ann('<p>visible</p>'), ann('')],
				[helloOld]: [ann('<p>old version</p>')]
			}
		});

		const { items, failures } = content(document, filesFor(helloBest, helloOld));

		expect(failures).toEqual([]);
		expect(items.map((item) => item.type)).toEqual(['comment', 'file', 'file']);
		expect(items[0]).toEqual({ type: 'comment', contentMarkdown: 'public' });

		const [, best, old] = items as Extract<(typeof items)[number], { type: 'file' }>[];
		expect(best.filename).toBe('hello.py');
		expect(best.assignmentName).toBe('Hello');
		expect(best.annotations).toHaveLength(1);
		expect(best.annotations[0].contentMarkdown).toBe('visible');
		expect(best.annotations[0].line).toBe(1);
		expect(best.annotations[0].code.lines.length).toBeGreaterThan(0);
		expect(old.annotations[0].contentMarkdown).toBe('old version');
	});

	it('reports every file it could not load instead of dropping its annotations', () => {
		const document = stored({
			blocks: [{ type: 'file', id: 'FileBlock001', ref: parseFileKey(helloOld) }],
			fileAnnotations: { [helloOld]: [ann('<p>a</p>')] }
		});

		const { items, failures } = content(document, new Map());

		expect(items).toEqual([]);
		expect(failures).toEqual([{ key: helloOld, reason: 'load-failed' }]);
	});
});

describe('annotatedFileRefs', () => {
	it('lists only file blocks that carry a student-visible annotation', () => {
		const document = stored({
			blocks: [
				{ type: 'file', id: 'FileBlock001', ref: parseFileKey(helloBest) },
				{ type: 'file', id: 'FileBlock002', ref: parseFileKey(helloOld) }
			],
			fileAnnotations: {
				[helloBest]: [ann('<p>visible</p>')],
				[helloOld]: [ann('<p>staff</p>', { staffOnly: true })]
			}
		});

		expect(annotatedFileRefs(document).map(fileKey)).toEqual([helloBest]);
	});
});
