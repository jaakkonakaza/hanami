import { describe, expect, it } from 'vitest';
import { htmlToMarkdown, markdownToHtml } from './markdown';
import { normalizeMathLatex } from '$lib/utils/math';

describe('htmlToMarkdown', () => {
	it('converts Tiptap-style HTML to Markdown', () => {
		expect(
			htmlToMarkdown(
				'<p>Use an <strong>f-string</strong>:</p><pre><code class="language-python">f"Hi {name}"</code></pre>'
			)
		).toBe('Use an **f-string**:\n\n```python\nf"Hi {name}"\n```');
	});

	it('converts lists', () => {
		expect(htmlToMarkdown('<ul><li>one</li><li>two</li></ul>')).toBe('-   one\n-   two');
	});

	it('round-trips explicit inline and display math nodes', () => {
		const markdown = 'Euler: $e^{i\\pi} + 1 = 0$\n\n$$\n\\frac{a}{b}\n$$';
		const html = markdownToHtml(markdown);

		expect(html).toContain('data-hanami-math="inline"');
		expect(html).toContain('data-hanami-math="block"');
		expect(htmlToMarkdown(html)).toBe(markdown);
	});

	it('normalizes multiline inline math into round-trippable Markdown', () => {
		const latex = normalizeMathLatex('a =\n b', 'inline');
		const html = markdownToHtml(`$${latex}$`);

		expect(latex).toBe('a = b');
		expect(html).toContain('data-hanami-math="inline"');
		expect(htmlToMarkdown(html)).toBe('$a = b$');
	});

	it('escapes inline math delimiters without double-escaping literal dollars', () => {
		const latex = normalizeMathLatex('a$b + c\\$d', 'inline');
		const html = markdownToHtml(`$${latex}$`);

		expect(latex).toBe('a\\$b + c\\$d');
		expect(html).toContain('data-latex="a\\$b + c\\$d"');
		expect(htmlToMarkdown(html)).toBe('$a\\$b + c\\$d$');
	});

	it('keeps literal dollar signs as text', () => {
		const markdown = htmlToMarkdown('<p>US$5 or AU$7</p>');
		const html = markdownToHtml(markdown);

		expect(markdown).toBe('US\\$5 or AU\\$7');
		expect(html).not.toContain('data-hanami-math');
		expect(html).toContain('US$5 or AU$7');
	});

	it('round-trips math ending in a backslash', () => {
		const html = '<p><span data-hanami-math="inline" data-latex="a\\"></span></p>';
		const markdown = htmlToMarkdown(html);

		expect(markdownToHtml(markdown)).toContain('data-latex="a\\"');
	});

	it('round-trips trailing backslashes before another formula', () => {
		const first = '<span data-hanami-math="inline" data-latex="x\\"></span>';
		const second = '<span data-hanami-math="inline" data-latex="y"></span>';
		const markdown = htmlToMarkdown(`<p>${first} and ${second}</p>`);
		const rendered = markdownToHtml(markdown);

		expect(rendered).toContain('data-latex="x\\"');
		expect(rendered).toContain('data-latex="y"');
	});
});

describe('markdownToHtml', () => {
	it('renders Markdown and round-trips editor HTML', () => {
		const html = '<p>Use an <em>f-string</em> here.</p>';
		expect(markdownToHtml(htmlToMarkdown(html))).toBe(html);
	});

	it('escapes raw HTML instead of passing it through', () => {
		const rendered = markdownToHtml('hello <script>alert(1)</script>');
		expect(rendered).not.toContain('<script>');
		expect(rendered).toContain('&lt;script&gt;');
	});

	it('escapes fenced-code language attributes', () => {
		const rendered = markdownToHtml('```x"onmouseover="alert(1)\ncode\n```');
		expect(rendered).toContain('class="language-x&quot;onmouseover=&quot;alert(1)"');
		expect(rendered).not.toContain(' onmouseover=');
	});

	it('strips javascript: and data: URL schemes from links and images', () => {
		expect(markdownToHtml('[click](javascript:alert(1))')).not.toContain('javascript:');
		expect(markdownToHtml('[x](vbscript:msgbox(1))')).not.toContain('vbscript:');
		expect(markdownToHtml('![x](data:text/html;base64,PHM+)')).not.toContain('data:text/html');
	});

	it('ignores whitespace/control chars used to smuggle a scheme', () => {
		expect(markdownToHtml('[x](java\tscript:alert(1))').toLowerCase()).not.toContain('javascript:');
	});

	it('keeps safe http(s)/mailto URLs', () => {
		expect(markdownToHtml('[x](https://example.com/a)')).toContain('https://example.com/a');
		expect(markdownToHtml('[x](mailto:a@example.com)')).toContain('mailto:a@example.com');
	});

	it('leaves malformed math syntax as text', () => {
		const rendered = markdownToHtml('The unfinished value is $x + 1.');
		expect(rendered).not.toContain('data-hanami-math');
		expect(rendered).toContain('$x + 1.');
	});
});
