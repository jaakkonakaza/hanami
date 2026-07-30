import { describe, expect, it } from 'vitest';
import { loadLowlightLanguages } from '$lib/utils/lowlight';
import { renderSanitizedHtml } from './render-sanitized-html';
import { sanitizeEditorHtml } from './sanitized-html';

describe('sanitizeEditorHtml', () => {
	it('keeps editor formatting and math metadata', () => {
		expect(
			sanitizeEditorHtml(
				'<p><strong>Result</strong> <span data-hanami-math="inline" data-latex="x^2"></span></p>'
			)
		).toBe(
			'<p><strong>Result</strong> <span data-hanami-math="inline" data-latex="x^2"></span></p>'
		);
	});

	it('removes executable markup and unsafe links', () => {
		const html = sanitizeEditorHtml(
			'<img src=x onerror=alert(1)><script>alert(1)</script><a href="javascript:alert(1)">Open</a>'
		);
		expect(html).toBe('<p><a rel="noopener noreferrer">Open</a></p>');
	});

	it('normalizes link isolation attributes', () => {
		expect(sanitizeEditorHtml('<a href="https://example.com" target="_blank">Open</a>')).toBe(
			'<p><a href="https://example.com" rel="noopener noreferrer">Open</a></p>'
		);
	});

	it('converts paired math delimiters without treating currency as math', () => {
		const html = sanitizeEditorHtml(
			'<p>Inline $x^2$ and embedded $$y^2$$ cost US$5 or AU$7.</p><p>$$z^2$$</p>'
		);

		expect(html).toContain('data-hanami-math="inline" data-latex="x^2"');
		expect(html).toContain('data-hanami-math="inline" data-latex="y^2"');
		expect(html).toContain('data-hanami-math="block" data-latex="z^2"');
		expect(html).toContain('US$5 or AU$7');
	});

	it('renders math and highlighted code into the server-safe presentation', async () => {
		await loadLowlightLanguages(['python']);
		const html = sanitizeEditorHtml(
			'<p>Area: <span data-hanami-math="inline" data-latex="x^2"></span></p><pre><code class="language-python">class Result:\n    return True</code></pre>'
		);
		const rendered = renderSanitizedHtml(html, ['python']);

		expect(rendered).toContain('class="katex"');
		expect(rendered).toContain('class="language-python hljs"');
		expect(rendered).toContain('class="hljs-keyword"');
		expect(rendered).toContain('class="hljs-title"');
	});

	it('does not use languages accumulated by another render', async () => {
		await loadLowlightLanguages(['python', 'scala']);
		const html = sanitizeEditorHtml(
			'<pre><code class="language-python">def greet(name):\n    return f"Hello {name}"</code></pre>'
		);

		const rendered = renderSanitizedHtml(html, ['scala']);

		expect(rendered).toContain('class="language-python hljs"');
		expect(rendered).not.toContain('class="hljs-');
		expect(rendered).toContain('def greet(name):');
	});

	it('keeps language-less code deterministic instead of auto-detecting it', async () => {
		await loadLowlightLanguages(['python']);
		const html = sanitizeEditorHtml('<pre><code>def greet(name):\n    return name</code></pre>');

		const rendered = renderSanitizedHtml(html, ['python']);

		expect(rendered).not.toContain('class="hljs-');
		expect(rendered).toContain('def greet(name):');
	});
});
