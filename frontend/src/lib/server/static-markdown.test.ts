import { describe, expect, it } from 'vitest';
import { renderStaticMarkdown } from './static-markdown';

describe('renderStaticMarkdown', () => {
	it('sanitizes raw HTML and unsafe links', async () => {
		const html = await renderStaticMarkdown(
			'hello <script>alert(1)</script>\n\n[unsafe](javascript:alert(2)) [safe](https://example.com)',
			'light-dark'
		);

		expect(html).not.toContain('<script>');
		expect(html).not.toContain('javascript:');
		expect(html).toContain('&lt;script&gt;');
		expect(html).toContain('https://example.com');
	});

	it('renders fenced code through the static highlighted-code component', async () => {
		const html = await renderStaticMarkdown(
			'```python title=example\ndef greet():\n    return 1\n```',
			'email'
		);

		expect(html).toContain('data-static-code');
		expect(html).toContain('def');
		expect(html).toMatch(/color:#ab5959/i);
		expect(html).not.toContain('title=example');
		expect(html).not.toContain('<!--');
	});

	it('renders accessible math with local HTML in the app and MathML in email', async () => {
		const app = await renderStaticMarkdown('Value: $x^2$', 'light-dark');
		const email = await renderStaticMarkdown('$$\\frac{a}{b}$$', 'email');

		expect(app).toContain('data-hanami-math="inline"');
		expect(app).toContain('class="katex-html"');
		expect(app).toContain('<math');
		expect(email).toContain('data-hanami-math="block"');
		expect(email).toContain('<math');
		expect(email).not.toContain('class="katex-html"');
		expect(email).toContain('aria-label="Math:');
	});
});
