import { describe, expect, it, vi } from 'vitest';
import { render } from 'svelte/server';
import { loadLowlightLanguages } from '$lib/utils/lowlight';
import MarkdownSourceEditor from './MarkdownSourceEditor.svelte';

function overlayText(body: string): string {
	const overlay = body.match(/<pre[\s\S]*?<code[^>]*>([\s\S]*?)<\/code>/);
	expect(overlay).not.toBeNull();
	return overlay![1]
		.replace(/<!--[\s\S]*?-->/g, '')
		.replace(/<[^>]+>/g, '')
		.replace(/&lt;/g, '<')
		.replace(/&gt;/g, '>')
		.replace(/&quot;/g, '"')
		.replace(/&#39;/g, "'")
		.replace(/&amp;/g, '&');
}

describe('MarkdownSourceEditor SSR', () => {
	it('aligns highlighted Markdown with the raw value without adding literal whitespace', async () => {
		await loadLowlightLanguages(['python']);
		const value = [
			'# Heading & <tags> "quoted"',
			'',
			'```python',
			'def greet(name):',
			'    return "Hello " + name',
			'```',
			'',
			"Tail with 'quotes'"
		].join('\n');

		const { body } = await render(MarkdownSourceEditor, {
			props: {
				value,
				oninput: vi.fn(),
				label: 'Markdown mode',
				placeholder: 'Write a comment'
			}
		});

		expect(body).toContain('hljs-keyword');
		expect(overlayText(body)).toBe(value);
	});
});
