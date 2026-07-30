import { expect, test, vi } from 'vitest';
import { render } from 'vitest-browser-svelte';
import { page, userEvent } from 'vitest/browser';
import type { Editor as TiptapEditor } from '@tiptap/core';
import { NodeSelection } from '@tiptap/pm/state';
import { tick } from 'svelte';
import Editor from './Editor.svelte';
import EditorStoryHarness from './EditorStoryHarness.svelte';
import { markdownToHtml } from '$lib/utils/markdown';

type EditorGetter = (() => TiptapEditor | null) | null;

function captureEditor() {
	let getter: EditorGetter = null;
	return {
		register(next: EditorGetter) {
			getter = next;
		},
		async mounted(): Promise<TiptapEditor> {
			await vi.waitFor(() => expect(getter?.()).not.toBeNull());
			const editor = getter?.();
			if (!editor) throw new Error('Editor did not mount');
			return editor;
		}
	};
}

function paste(editor: TiptapEditor, text: string, html?: string): void {
	const clipboardData = new DataTransfer();
	clipboardData.setData('text/plain', text);
	if (html) clipboardData.setData('text/html', html);
	editor.view.dom.dispatchEvent(
		new ClipboardEvent('paste', { bubbles: true, cancelable: true, clipboardData })
	);
}

test('replaces the server-shaped fallback with one hydrated Tiptap view', async () => {
	const editor = captureEditor();
	await render(Editor, {
		props: {
			annotation: { id: 'hydrated-comment', content: '<p>Hydrated once</p>' },
			registerEditor: editor.register,
			deleteComment: vi.fn(),
			onContentChange: vi.fn()
		}
	});

	await editor.mounted();
	expect(document.querySelectorAll('#annotation-editor-hydrated-comment > .tiptap')).toHaveLength(
		1
	);
	expect(document.querySelector('#annotation-editor-hydrated-comment')?.textContent).toBe(
		'Hydrated once'
	);
});

test('hydrates explicit math nodes and preserves their LaTeX source', async () => {
	const editor = captureEditor();
	const onContentChange = vi.fn();
	await render(Editor, {
		props: {
			annotation: { id: 'math-comment', content: markdownToHtml('Euler: $e^{i\\pi}+1=0$') },
			registerEditor: editor.register,
			deleteComment: vi.fn(),
			onContentChange
		}
	});

	await editor.mounted();
	const math = document.querySelector<HTMLElement>('[data-hanami-math="inline"]');
	expect(math).not.toBeNull();
	expect(math).toHaveAttribute('data-latex', 'e^{i\\pi}+1=0');
	expect(math?.querySelector('math')).not.toBeNull();
	expect(math).toHaveAttribute('aria-label', 'Math: e^{i\\pi}+1=0');
});

test('converts math delimiters from stored editor text', async () => {
	const editor = captureEditor();
	await render(Editor, {
		props: {
			annotation: {
				id: 'text-math-comment',
				content: '<p>Inline $x^2$ and embedded $$y^2$$ cost US$5.</p><p>$$z^2$$</p>'
			},
			registerEditor: editor.register,
			deleteComment: vi.fn(),
			onContentChange: vi.fn()
		}
	});

	await editor.mounted();
	const inlineMath = document.querySelectorAll('[data-hanami-math="inline"]');
	expect(inlineMath).toHaveLength(2);
	expect(inlineMath[0]).toHaveAttribute('data-latex', 'x^2');
	expect(inlineMath[1]).toHaveAttribute('data-latex', 'y^2');
	expect(document.querySelector('[data-hanami-math="block"]')).toHaveAttribute('data-latex', 'z^2');
	expect(document.querySelector('.tiptap')?.textContent).toContain('cost US$5');
});

test('normalizes math copied from editor HTML', async () => {
	const editor = captureEditor();
	await render(Editor, {
		props: {
			annotation: {
				id: 'pasted-math-comment',
				content: '<p><span data-hanami-math="inline" data-latex="a$b\n + c"></span></p>'
			},
			registerEditor: editor.register,
			deleteComment: vi.fn(),
			onContentChange: vi.fn()
		}
	});

	await editor.mounted();
	expect(document.querySelector('[data-hanami-math="inline"]')).toHaveAttribute(
		'data-latex',
		'a\\$b + c'
	);
});

test('converts typed and pasted math delimiters', async () => {
	const editorCapture = captureEditor();
	const annotation = { id: 'math-shortcuts-comment', content: '<p></p>' };
	await render(Editor, {
		props: {
			annotation,
			registerEditor: editorCapture.register,
			deleteComment: vi.fn(),
			onContentChange: (content) => (annotation.content = content)
		}
	});

	const editor = await editorCapture.mounted();
	editor.commands.focus('end');
	editor.commands.insertContent('Typed $x^2');
	editor.view.focus();
	await vi.waitFor(() => expect(document.activeElement).toBe(editor.view.dom));
	await userEvent.keyboard('$');
	await vi.waitFor(() =>
		expect(editor.getJSON().content?.[0].content?.at(-1)).toMatchObject({
			type: 'inlineMath',
			attrs: { latex: 'x^2' }
		})
	);

	editor.commands.insertContent('<p></p>');
	editor.commands.focus('end');
	paste(editor, 'Pasted $y^2$ and $$z^2$$');
	await vi.waitFor(() => {
		const latex = Array.from(document.querySelectorAll('[data-hanami-math="inline"]')).map((node) =>
			node.getAttribute('data-latex')
		);
		expect(latex).toEqual(['x^2', 'y^2', 'z^2']);
	});
});

test('infers a code language from pasted HTML', async () => {
	const editorCapture = captureEditor();
	await render(Editor, {
		props: {
			annotation: { id: 'code-language-paste-comment', content: '<p></p>' },
			registerEditor: editorCapture.register,
			deleteComment: vi.fn(),
			onContentChange: vi.fn()
		}
	});

	const editor = await editorCapture.mounted();
	editor.commands.focus('end');
	paste(editor, 'print("hello")', '<pre><code class="language-python">print("hello")</code></pre>');

	await vi.waitFor(() =>
		expect(editor.getJSON().content?.at(-1)).toMatchObject({
			type: 'codeBlock',
			attrs: { language: 'python' }
		})
	);
});

test('edits selected math in place and renders it when the caret leaves', async () => {
	const editorCapture = captureEditor();
	const annotation = { id: 'inline-math-comment', content: markdownToHtml('Euler: $x$') };
	const onContentChange = vi.fn((content: string) => (annotation.content = content));
	await render(Editor, {
		props: {
			annotation,
			registerEditor: editorCapture.register,
			deleteComment: vi.fn(),
			onContentChange
		}
	});

	const editor = await editorCapture.mounted();
	let mathPosition = -1;
	editor.state.doc.descendants((node, position) => {
		if (node.type.name === 'inlineMath') mathPosition = position;
	});
	editor.commands.setNodeSelection(mathPosition);

	const source = page.getByRole('textbox', { name: 'LaTeX source' });
	await expect.element(source).toHaveValue('x');
	await source.fill('e^{i\\pi}+1=0');
	expect(onContentChange.mock.calls.at(-1)?.[0]).toContain('data-latex="e^{i\\pi}+1=0"');
	await expect.element(source).toBeInTheDocument();
	expect(document.activeElement).toBe(source.element());
	await userEvent.keyboard('{ArrowRight}');

	await expect.element(source).not.toBeInTheDocument();
	const rendered = document.querySelector<HTMLElement>('[data-hanami-math="inline"]');
	expect(rendered).toHaveAttribute('aria-label', 'Math: e^{i\\pi}+1=0');
	expect(rendered?.querySelector('math')).not.toBeNull();
	expect(onContentChange.mock.calls.at(-1)?.[0]).toContain('data-latex="e^{i\\pi}+1=0"');
	await userEvent.click(rendered!);
	await expect.element(source).toHaveValue('e^{i\\pi}+1=0');
});

test('inserts a new math field directly in the comment', async () => {
	const editorCapture = captureEditor();
	const annotation = { id: 'new-math-comment', content: '<p>Value: </p>' };
	const onContentChange = vi.fn((content: string) => (annotation.content = content));
	await render(Editor, {
		props: {
			annotation,
			registerEditor: editorCapture.register,
			deleteComment: vi.fn(),
			onContentChange
		}
	});

	const editor = await editorCapture.mounted();
	editor.commands.focus('end');
	await page.getByRole('button', { name: 'Insert math' }).click();
	const source = page.getByRole('textbox', { name: 'LaTeX source' });
	await vi.waitFor(() => expect(document.activeElement).toBe(source.element()));
	await source.fill('x^2');
	await userEvent.keyboard('{Enter}');

	await expect.element(source).not.toBeInTheDocument();
	expect(document.querySelector('[data-hanami-math="inline"]')).toHaveAttribute(
		'aria-label',
		'Math: x^2'
	);
});

test('inserts math when a block node is selected', async () => {
	const editorCapture = captureEditor();
	const annotation = {
		id: 'block-selection-math-comment',
		content: '<p>Replace me</p><p>Keep me</p>'
	};
	await render(Editor, {
		props: {
			annotation,
			registerEditor: editorCapture.register,
			deleteComment: vi.fn(),
			onContentChange: (content) => (annotation.content = content)
		}
	});

	const editor = await editorCapture.mounted();
	editor.chain().focus().setNodeSelection(0).run();
	(page.getByRole('button', { name: 'Insert math' }).element() as HTMLButtonElement).click();

	expect(editor.getJSON()).toMatchObject({
		content: [{ content: [{ type: 'inlineMath' }] }, { content: [{ text: 'Keep me' }] }]
	});
	expect(editor.state.selection).toBeInstanceOf(NodeSelection);
	expect(document.querySelector('input[aria-label="LaTeX source"]')).not.toBeNull();
});

test('disables math insertion inside code blocks', async () => {
	const editor = captureEditor();
	await render(Editor, {
		props: {
			annotation: { id: 'code-math-comment', content: '<pre><code>value</code></pre>' },
			registerEditor: editor.register,
			deleteComment: vi.fn(),
			onContentChange: vi.fn()
		}
	});

	await editor.mounted();

	await expect.element(page.getByRole('button', { name: 'Insert math' })).toBeDisabled();
});

test('opens formatting controls from the editor context menu', async () => {
	const editorCapture = captureEditor();
	const annotation = { id: 'context-menu-comment', content: '<p>Format me</p>' };
	await render(Editor, {
		props: {
			annotation,
			registerEditor: editorCapture.register,
			deleteComment: vi.fn(),
			onContentChange: (content) => (annotation.content = content)
		}
	});
	const editor = await editorCapture.mounted();
	editor.commands.focus('end');
	const surface = editor.view.dom;
	surface.dispatchEvent(
		new MouseEvent('contextmenu', {
			bubbles: true,
			cancelable: true,
			clientX: 120,
			clientY: 80
		})
	);

	await page.getByRole('menuitem', { name: 'Heading 1' }).click();
	await vi.waitFor(() => expect(editor.isActive('heading', { level: 1 })).toBe(true));
});

test('moves formatting groups into the actions menu progressively', async () => {
	const editorCapture = captureEditor();
	await render(Editor, {
		props: {
			annotation: { id: 'toolbar-overflow-comment', content: '<p>Compact toolbar</p>' },
			registerEditor: editorCapture.register,
			deleteComment: vi.fn(),
			onContentChange: vi.fn()
		}
	});
	const editor = await editorCapture.mounted();
	const root = editor.view.dom.closest<HTMLElement>('.app')!;
	root.style.width = '250px';

	await vi.waitFor(() => {
		expect(
			document.querySelector<HTMLElement>('[data-editor-toolbar-divider]')?.classList
		).toContain('hidden');
	});
	const actionsButton = page
		.getByRole('button', { name: 'Comment actions' })
		.element() as HTMLButtonElement;
	actionsButton.click();
	await expect.element(page.getByRole('menuitem', { name: 'Bold' })).toBeVisible();
	await expect.element(page.getByRole('menuitem', { name: 'Heading 1' })).not.toBeInTheDocument();

	actionsButton.click();
	await expect.element(page.getByRole('menuitem', { name: 'Bold' })).not.toBeInTheDocument();
	root.style.width = '170px';
	await vi.waitFor(() =>
		expect(
			root.querySelector<HTMLElement>('[aria-label="Heading 1"]')?.closest('.hidden')
		).not.toBeNull()
	);
	actionsButton.click();
	await expect.element(page.getByRole('menuitem', { name: 'Heading 1' })).toBeVisible();
});

test('outlines only the focused code block and keeps its padding compact', async () => {
	const editorCapture = captureEditor();
	await render(Editor, {
		props: {
			annotation: {
				id: 'focused-code-comment',
				content: '<p>Before</p><pre><code>const value = 1;</code></pre>'
			},
			registerEditor: editorCapture.register,
			deleteComment: vi.fn(),
			onContentChange: vi.fn()
		}
	});

	const editor = await editorCapture.mounted();
	editor.commands.focus('end');
	const codePosition = editor.state.doc.content.size - 3;
	editor.commands.setTextSelection(codePosition);
	editor.view.focus();

	const codeBlock = document.querySelector<HTMLElement>('.tiptap pre')!;
	await vi.waitFor(() => expect(codeBlock).toHaveAttribute('data-active-code-block'));
	expect(getComputedStyle(codeBlock).padding).toBe('22px 12px 10px');
});

test('preserves dollar signs and backticks while typing Markdown', async () => {
	await render(EditorStoryHarness, { props: { content: '', markdown: true } });

	const source = page.getByRole('textbox', { name: 'Markdown mode' });
	const markdown = 'Cost $5 and a ` marker';
	await source.fill(markdown);
	await tick();
	await tick();

	await expect.element(source).toHaveValue(markdown);
});

test('applies a link with Enter from the URL field', async () => {
	const editorCapture = captureEditor();
	const onContentChange = vi.fn();
	await render(Editor, {
		props: {
			annotation: { id: 'link-comment', content: '<p>Link me</p>' },
			registerEditor: editorCapture.register,
			deleteComment: vi.fn(),
			onContentChange
		}
	});

	const editor = await editorCapture.mounted();
	editor.chain().focus().selectAll().run();
	await page.getByRole('button', { name: 'Add or edit link' }).click();
	const input = page.getByRole('textbox', { name: 'Link URL' });
	await input.fill('https://example.com');
	await userEvent.keyboard('{Enter}');

	await expect.element(page.getByRole('dialog', { name: 'Add link' })).not.toBeInTheDocument();
	expect(onContentChange).toHaveBeenCalled();
	expect(onContentChange.mock.calls.at(-1)?.[0]).toContain('href="https://example.com/"');
});

test('rejects unsafe links without changing the document', async () => {
	const editorCapture = captureEditor();
	const onContentChange = vi.fn();
	await render(Editor, {
		props: {
			annotation: { id: 'unsafe-link-comment', content: '<p>Link me</p>' },
			registerEditor: editorCapture.register,
			deleteComment: vi.fn(),
			onContentChange
		}
	});

	const editor = await editorCapture.mounted();
	editor.chain().focus().selectAll().run();
	await page.getByRole('button', { name: 'Add or edit link' }).click();
	await page.getByRole('textbox', { name: 'Link URL' }).fill('javascript:alert(1)');
	await userEvent.keyboard('{Enter}');

	await expect.element(page.getByText('Enter a valid HTTP, HTTPS, or email link.')).toBeVisible();
	await expect.element(page.getByRole('dialog', { name: 'Add link' })).toBeVisible();
	expect(editor.getHTML()).not.toContain('href=');
	expect(onContentChange).not.toHaveBeenCalled();
});
