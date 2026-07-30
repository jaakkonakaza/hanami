import { describe, expect, it, vi } from 'vitest';
import { render } from 'svelte/server';
import { COURSE_HIGHLIGHT_LANGUAGES_CONTEXT } from '$lib/course/highlight-languages-context';
import { loadLowlightLanguages } from '$lib/utils/lowlight';
import Editor from './Editor.svelte';

describe('Editor SSR', () => {
	it('renders normalized comment content before Tiptap hydrates', async () => {
		const { body } = await render(Editor, {
			props: {
				annotation: { id: 'server-comment', content: '<p>Visible from the server</p>' },
				registerEditor: vi.fn(),
				deleteComment: vi.fn(),
				onContentChange: vi.fn()
			}
		});

		expect(body).toContain('Visible from the server');
		expect(body).toContain('annotation-editor-server-comment');
		expect(body).toContain(
			'editor-fallback tiptap ProseMirror m-0 prose prose-sm w-full max-w-none px-5 py-[var(--comment-editor-padding-block,1rem)]'
		);
	});

	it('reserves the empty editor line and placeholder on the server', async () => {
		const { body } = await render(Editor, {
			props: {
				annotation: { id: 'empty-comment', content: '<p></p>' },
				registerEditor: vi.fn(),
				deleteComment: vi.fn(),
				onContentChange: vi.fn()
			}
		});

		expect(body).toContain('class="is-editor-empty"');
		expect(body).toContain('data-placeholder="Write a comment…"');
	});

	it('renders math and syntax highlighting before hydration', async () => {
		await loadLowlightLanguages(['python']);
		const { body } = await render(Editor, {
			props: {
				annotation: {
					id: 'rich-comment',
					content:
						'<p><span data-hanami-math="inline" data-latex="x^2"></span></p><pre><code class="language-python">class Result:\n    return True</code></pre>'
				},
				registerEditor: vi.fn(),
				deleteComment: vi.fn(),
				onContentChange: vi.fn()
			},
			context: new Map([[COURSE_HIGHLIGHT_LANGUAGES_CONTEXT, () => ['python']]])
		});

		expect(body).toContain('class="katex"');
		expect(body).toContain('class="language-python hljs"');
		expect(body).toContain('class="hljs-keyword"');
	});
});
