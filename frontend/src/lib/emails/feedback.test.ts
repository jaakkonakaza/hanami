import { describe, expect, it } from 'vitest';
import { renderEmail } from '$lib/emails/server/email-renderer.server';
import { renderStaticMarkdown } from '$lib/server/static-markdown';
import Feedback from './Feedback.svelte';
import { serverSanitizedHtml } from '$lib/html/sanitized-html';

const code = {
	lines: [
		{
			line: 1,
			tokens: [
				{ text: 'def ', color: '#ab5959', colorDark: null, highlighted: false },
				{ text: 'greet', color: '#59873a', colorDark: null, highlighted: true },
				{ text: '(name):', color: '#999999', colorDark: null, highlighted: false }
			]
		},
		{ line: 2, tokens: [] }
	]
};

describe('Feedback email', () => {
	it('renders file items with readable syntax colors and the annotation highlight', async () => {
		const html = await renderEmail(Feedback, {
			title: 'Week 1 feedback',
			graderName: 'Taylor TA',
			replyToEmail: 'taylor@example.test',
			items: [
				{ type: 'comment', contentHtml: serverSanitizedHtml('<p>Well done.</p>') },
				{
					type: 'file',
					filename: 'hello.py',
					annotations: [
						{
							line: 1,
							code,
							contentHtml: serverSanitizedHtml('<p>Descriptive name.</p>'),
							tone: 'good'
						}
					]
				}
			],
			reviewUrl: 'https://example.com/review'
		});

		expect(html).toContain('Week 1 feedback');
		expect(html).toContain('Feedback from Taylor TA');
		expect(html).toContain('id="hanami-header"');
		expect(html).toContain('hello.py:1');
		// Token colours live in one stylesheet per block, keyed by a `data-t` index on each span.
		expect(html).toContain('color:#ab5959');
		expect(html).toContain('color:#517b35');
		expect(html.match(/background-color:#dcfce7/g)).toHaveLength(1);
		const highlighted = html.match(/\[data-t="(\d+)"\]\{color:[^}]*background-color:#dcfce7/)?.[1];
		expect(highlighted).toBeDefined();
		expect(html).toContain(`<span data-t="${highlighted}">greet</span>`);
		// Dark-mode token styles sit behind a preference query rather than on the span.
		const darkAt = html.indexOf('@media (prefers-color-scheme: dark)');
		expect(darkAt).toBeGreaterThan(-1);
		expect(html.slice(darkAt)).toContain('#14532d');
		expect(html).not.toContain('border-left');
		expect(html).toContain('white-space:pre');
		expect(html).toContain('<p>Descriptive name.</p>');
		expect(html).not.toMatch(/border:\s*1px solid #b4b4bc/);
		expect(html).toContain('color:rgb(54, 60, 57)');
		expect(html).not.toContain('Submission:');
		expect(html).toContain('Open feedback in Hanami');
		expect(html).toContain(
			'Replying to this email sends your message to the assistant at taylor@example.test.'
		);
		expect(html).not.toContain('Arial');
		expect(html).not.toContain('DM Mono');
	});

	it('drops the hydration markers a mail client cannot read, keeping conditional comments', async () => {
		const html = await renderEmail(Feedback, {
			title: 'Week 1 feedback',
			items: [{ type: 'comment', contentHtml: serverSanitizedHtml('<p>Well done.</p>') }],
			reviewUrl: 'https://example.com/review'
		});

		expect(html).not.toContain('<!---->');
		expect(html).not.toContain('<!--[-->');
		expect(html).toContain('<!--[if mso]>');
	});

	it('renders items in order, comment items as prose', async () => {
		const html = await renderEmail(Feedback, {
			title: 'Week 1 feedback',
			items: [
				{ type: 'comment', contentHtml: serverSanitizedHtml('<p>Well done.</p>') },
				{ type: 'comment', contentHtml: serverSanitizedHtml('<p>Intro comment.</p>') },
				{
					type: 'file',
					filename: 'hello.py',
					annotations: [
						{
							line: 1,
							code,
							contentHtml: serverSanitizedHtml('<p>Descriptive name.</p>'),
							tone: 'note'
						}
					]
				},
				{ type: 'comment', contentHtml: serverSanitizedHtml('<p>Closing thoughts.</p>') }
			],
			reviewUrl: 'https://example.com/review'
		});

		expect(html).toContain('<p>Intro comment.</p>');
		expect(html).toContain('<p>Closing thoughts.</p>');
		const positions = [
			html.indexOf('<p>Well done.</p>'),
			html.indexOf('<p>Intro comment.</p>'),
			html.indexOf('hello.py:1'),
			html.indexOf('<p>Descriptive name.</p>'),
			html.indexOf('<p>Closing thoughts.</p>')
		];
		for (const position of positions) expect(position).toBeGreaterThan(-1);
		expect([...positions].sort((a, b) => a - b)).toEqual(positions);
	});

	it('renders assignment context without cluttering the email with submission metadata', async () => {
		const html = await renderEmail(Feedback, {
			title: 'Week 1 feedback',
			items: [
				{
					type: 'file',
					filename: 'hello.py',
					assignmentName: 'Hello world',
					annotations: [
						{ line: 1, code, contentHtml: serverSanitizedHtml('<p>First.</p>'), tone: 'improve' },
						{
							line: 2,
							code: { lines: [] },
							contentHtml: serverSanitizedHtml('<p>Second.</p>'),
							tone: 'info'
						}
					]
				}
			],
			reviewUrl: ''
		});

		expect(html).toContain('Assignment: Hello world');
		expect(html).not.toContain('Submission:');
		expect(html.indexOf('hello.py')).toBeLessThan(html.indexOf('Assignment:'));
		expect(html.indexOf('Assignment:')).toBeLessThan(html.indexOf('hello.py:1'));
		expect(html.indexOf('Assignment:')).toBeLessThan(html.indexOf('<p>First.</p>'));
	});

	it('syntax highlights fenced code in comment bodies', async () => {
		const contentHtml = await renderStaticMarkdown(
			'```python\ndef greet(name):\n    return name\n```',
			'email'
		);
		const html = await renderEmail(Feedback, {
			title: 'Feedback',
			items: [{ type: 'comment', contentHtml }],
			reviewUrl: ''
		});

		expect(html).toContain('data-static-code');
		expect(html).toContain('def');
		expect(html).toMatch(/color:#ab5959/i);
	});
});
