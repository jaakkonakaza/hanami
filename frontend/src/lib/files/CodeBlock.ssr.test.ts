import { describe, expect, it, vi } from 'vitest';
import { render } from 'svelte/server';
import { newAnnotation } from '$lib/annotations/annotations';
import type { LineData } from '$lib/files/highlight-model';
import CodeBlock from './CodeBlock.svelte';
import { estimateEditorHeight, serverCodeLayout } from './codeblock-ssr-layout';
import FilePreviewUnavailable from './FilePreviewUnavailable.svelte';

const lines: LineData = {
	paletteId: 'test',
	palette: [
		{
			colorLight: '#000',
			colorDark: '#fff',
			colorGithubLight: undefined,
			colorGithubDark: undefined,
			colorCatppuccinLatte: undefined,
			colorCatppuccinMocha: undefined
		}
	],
	lines: [
		{
			line: 1,
			isTemplate: false,
			tokens: [{ text: 'const answer = 42;', style: 0 }]
		}
	]
};

describe('CodeBlock SSR', () => {
	it('renders annotation highlights and comment content before hydration', () => {
		const annotation = newAnnotation(
			{ startLine: 1, startColumn: 7, endLine: 1, endColumn: 13 },
			{
				id: 'ServerAnnot1',
				contentHtml: '<p>Visible beside server-rendered code</p>'
			}
		);
		const { body } = render(CodeBlock, {
			props: {
				lines,
				annotations: [annotation],
				onAnnotationContentChange: vi.fn()
			}
		});

		expect(body).toContain('id="a-ServerAnnot1"');
		expect(body).not.toContain('annotation-editor-ServerAnnot1');
		expect(body).toContain('Visible beside server-rendered code');
		// The server render places highlights from estimated columns so they do not pop in on hydration.
		expect(body).toContain('class="hitarea');
	});

	it('keeps the initial comment estimates within the authored layout contract', () => {
		expect(estimateEditorHeight('<p>Short comment</p>', false)).toBe(72);
		expect(estimateEditorHeight('<p>Short comment</p>', true)).toBe(100);
		expect(
			estimateEditorHeight('<h1>Title</h1><p>Body</p><pre><code>a\nb</code></pre>', false)
		).toBe(191);
		// The placeholder paragraph an empty comment renders, so the card is never estimated flat.
		expect(estimateEditorHeight('', false)).toBe(72);
	});

	it('offsets only the lines following a server-rendered comment', () => {
		const layout = serverCodeLayout(3, [
			{ id: 'comment', endLine: 1, html: '<p>Comment</p>', staffOnly: false }
		]);

		expect(layout.editorHeights).toEqual({ comment: 72 });
		expect(layout.lineRects).toEqual([
			{ top: 14.08, bottom: 32.58, height: 18.5 },
			{ top: 104.58, bottom: 123.08, height: 18.5 },
			{ top: 123.08, bottom: 141.58, height: 18.5 }
		]);
	});

	it('seeds collapsed template geometry from rendered rows', () => {
		const layout = serverCodeLayout(
			6,
			[],
			[
				{
					startIdx: 0,
					endIdx: 5,
					firstContentIdx: 1,
					lastContentIdx: 4,
					key: 'template',
					collapsible: true,
					collapsed: true,
					hiddenLineCount: 4
				}
			]
		);

		expect(layout.lineRects).toEqual([
			undefined,
			{ top: 14.08, bottom: 32.58, height: 18.5 },
			undefined,
			undefined,
			{ top: 51.08, bottom: 69.58, height: 18.5 },
			undefined
		]);
	});

	it('collapses template blocks to their boundary lines by default', () => {
		const templateLines: LineData = {
			...lines,
			lines: ['first', 'second', 'third', 'last'].map((text, index) => ({
				line: index + 1,
				isTemplate: true,
				tokens: [{ text, style: 0 }]
			}))
		};
		const { body } = render(CodeBlock, {
			props: { lines: templateLines, annotations: [], annotatable: false }
		});

		expect(body).toContain('data-line="1"');
		expect(body).not.toContain('data-line="2"');
		expect(body).not.toContain('data-line="3"');
		expect(body).toContain('data-line="4"');
		expect(body).toContain('Expand template block');
		expect(body).toContain('2 hidden lines');
		expect(body).toContain('Template');
		expect(body).toContain('top:14.08px; height:55.5px;');
	});

	it('uses singular copy for one hidden template line', () => {
		const templateLines: LineData = {
			...lines,
			lines: ['first', 'hidden', 'last'].map((text, index) => ({
				line: index + 1,
				isTemplate: true,
				tokens: [{ text, style: 0 }]
			}))
		};
		const { body } = render(CodeBlock, {
			props: { lines: templateLines, annotations: [], annotatable: false }
		});

		expect(body).toContain('1 hidden line');
		expect(body).not.toContain('1 hidden lines');
	});
});

describe('FilePreviewUnavailable SSR', () => {
	it('links direct files and source archives without embedding content', () => {
		const direct = render(FilePreviewUnavailable, {
			props: {
				filename: 'large.py',
				download: {
					aplusUrl: 'https://aplus.example/files/large.py',
					source: 'file'
				}
			}
		}).body;
		const archive = render(FilePreviewUnavailable, {
			props: {
				filename: 'large.py',
				download: {
					aplusUrl: 'https://aplus.example/files/submission.zip',
					source: 'archive'
				}
			}
		}).body;

		expect(direct).toContain('https://aplus.example/files/large.py');
		expect(direct).toContain('Download large.py');
		expect(archive).toContain('https://aplus.example/files/submission.zip');
		expect(archive).toContain('Download source archive');
	});
});
