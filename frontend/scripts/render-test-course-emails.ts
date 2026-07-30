import { readFile, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import { createTestCourseRendererServer } from './test-course-renderer-server';
import type { Component } from 'svelte';
import type { Document, StoredDocument } from '../src/lib/documents/schema';
import type { Annotation, SourceRegion } from '../src/lib/annotations/annotations';
import type { LineData } from '../src/lib/files/highlight-model';
import type { StaticCodeBlock } from '../src/lib/static-code/model';
import type { RenderedEmailItem } from '../src/lib/emails/types';
import type { FileRef } from '../src/lib/submissions/model/file-ref';
import type { AnnotationTone } from '../src/lib/annotations/models';

function argument(name: string): string {
	const index = process.argv.indexOf(name);
	if (index < 0 || !process.argv[index + 1]) throw new Error(`Missing ${name}`);
	return process.argv[index + 1];
}

type PlanEntry = { alias: string; studentId: number; documentId: string };
type DocumentEntry = { alias: string; studentId: number; document: StoredDocument };

const HIGHLIGHT_LANGUAGES = ['python', 'scala'] as const;

const runtime = JSON.parse(await readFile(argument('--runtime'), 'utf8'));
const documents: DocumentEntry[] = JSON.parse(await readFile(argument('--documents'), 'utf8'));
const plan: PlanEntry[] = JSON.parse(await readFile(argument('--plan'), 'utf8'));
const courseRoot = argument('--course-root');
const origin = argument('--origin').replace(/\/+$/, '');
const output = argument('--output');
const aliases = JSON.parse(
	await readFile(resolve(courseRoot, 'fixtures/assignment-aliases.json'), 'utf8')
);
const people = JSON.parse(await readFile(resolve(courseRoot, 'fixtures/people.json'), 'utf8'));

const slug: string = runtime.courseSlug;
if (!slug) throw new Error('Missing courseSlug in the runtime manifest');
const graderName: string = people.graders[0].name;
const replyToEmail = `${people.graders[0].tag}@example.test`;

const vite = await createTestCourseRendererServer('emails');
try {
	const { renderEmail } = (await vite.ssrLoadModule(
		'/src/lib/emails/server/email-renderer.server.ts'
	)) as {
		renderEmail: (
			component: Component<Record<string, unknown>>,
			props: Record<string, unknown>
		) => Promise<string>;
	};
	const { renderStaticMarkdown } = (await vite.ssrLoadModule(
		'/src/lib/server/static-markdown.ts'
	)) as {
		renderStaticMarkdown: (markdown: string, colorScheme: 'email') => Promise<string>;
	};
	const { default: Feedback } = (await vite.ssrLoadModule('/src/lib/emails/Feedback.svelte')) as {
		default: Component<Record<string, unknown>>;
	};
	const { deserializeDocument } = (await vite.ssrLoadModule('/src/lib/documents/schema.ts')) as {
		deserializeDocument: (doc: StoredDocument) => Document;
	};
	const annotations = (await vite.ssrLoadModule('/src/lib/annotations/annotations.ts')) as {
		compareAnnotationPosition: (a: Annotation, b: Annotation) => number;
		contentMarkdown: (a: Annotation) => string;
		isEmptyAnnotation: (a: Annotation) => boolean;
		isStaffOnly: (a: Annotation) => boolean;
		regionOf: (a: Annotation) => SourceRegion;
		startLine: (a: Annotation) => number;
		tone: (a: Annotation) => AnnotationTone;
	};
	const { staticCodeForRegion } = (await vite.ssrLoadModule('/src/lib/static-code/build.ts')) as {
		staticCodeForRegion: (code: LineData, region: SourceRegion) => StaticCodeBlock;
	};
	const { highlightToLines, langForFilename } = (await vite.ssrLoadModule(
		'/src/lib/server/highlighter.ts'
	)) as {
		highlightToLines: (input: { code: string; lang: string }) => Promise<LineData>;
		langForFilename: (filename: string, configured: readonly string[]) => Promise<string>;
	};
	const { htmlToMarkdown } = (await vite.ssrLoadModule('/src/lib/utils/markdown.ts')) as {
		htmlToMarkdown: (html: string) => string;
	};
	const { fileKey } = (await vite.ssrLoadModule('/src/lib/submissions/model/file-ref.ts')) as {
		fileKey: (ref: FileRef) => string;
	};

	const rendered = [];
	for (const target of plan) {
		const entry = documents.find(
			(item) => item.alias === target.alias && item.studentId === target.studentId
		);
		if (!entry) throw new Error(`No document fixture for ${target.alias}/${target.studentId}`);
		const doc = deserializeDocument(entry.document);
		const items: RenderedEmailItem[] = [];
		for (const block of doc.blocks) {
			if (block.type === 'comment') {
				if (block.staffOnly) continue;
				items.push({
					type: 'comment',
					contentHtml: await renderStaticMarkdown(htmlToMarkdown(block.content), 'email')
				});
				continue;
			}
			const key = fileKey(block.ref);
			const visible = (doc.fileAnnotations[key] ?? [])
				.filter(
					(annotation) =>
						!annotations.isStaffOnly(annotation) && !annotations.isEmptyAnnotation(annotation)
				)
				.toSorted(annotations.compareAnnotationPosition);
			if (visible.length === 0) continue;
			const metadata = aliases[entry.alias];
			const sourceText = await readFile(
				resolve(courseRoot, 'templates', metadata.module, entry.alias, block.ref.filename),
				'utf8'
			);
			const language = await langForFilename(block.ref.filename, HIGHLIGHT_LANGUAGES);
			const code = await highlightToLines({ code: sourceText, lang: language });
			items.push({
				type: 'file',
				filename: block.ref.filename,
				assignmentName: aliases[entry.alias].title,
				annotations: await Promise.all(
					visible.map(async (annotation) => ({
						line: annotations.startLine(annotation),
						code: staticCodeForRegion(code, annotations.regionOf(annotation)),
						contentHtml: await renderStaticMarkdown(
							annotations.contentMarkdown(annotation),
							'email'
						),
						tone: annotations.tone(annotation)
					}))
				)
			});
		}
		const subject = doc.title.trim() || 'Feedback';
		const reviewUrl = `${origin}/${slug}/feedbacks/${target.documentId}`;
		const html = await renderEmail(Feedback, {
			title: subject,
			items,
			reviewUrl,
			graderName,
			replyToEmail
		});
		rendered.push({ studentId: target.studentId, documentId: target.documentId, subject, html });
		console.log(`Rendered feedback email for ${entry.alias} (document ${target.documentId})`);
	}
	await writeFile(output, JSON.stringify(rendered, null, 2) + '\n');
} finally {
	await vite.close();
}
