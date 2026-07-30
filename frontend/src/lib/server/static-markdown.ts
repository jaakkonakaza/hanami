import { Marked, type Tokens } from 'marked';
import { render } from 'svelte/server';
import {
	createMarkdownRenderer,
	sanitizeMarkdownToken,
	type MarkdownCode
} from '$lib/utils/markdown';
import { staticCodeFromSource } from '$lib/server/static-code';
import StaticCode from '$lib/static-code/StaticCode.svelte';
import { mathMarkdownExtensions } from '$lib/utils/math';
import { mathRenderer } from '$lib/utils/render-math';
import { serverSanitizedHtml, type SanitizedHtml } from '$lib/html/sanitized-html';

export type StaticHtmlColorScheme = 'email' | 'light-dark';

export async function renderStaticMarkdown(
	markdown: string,
	colorScheme: StaticHtmlColorScheme
): Promise<SanitizedHtml> {
	const renderedCode = new WeakMap<Tokens.Code, string>();
	const renderer = createMarkdownRenderer(
		({ token }: MarkdownCode) => renderedCode.get(token) ?? ''
	);
	const parser = new Marked({
		extensions: mathMarkdownExtensions(
			mathRenderer(colorScheme === 'email' ? 'mathml' : 'htmlAndMathml')
		)
	});
	const html = await parser.parse(markdown, {
		renderer,
		gfm: true,
		async: true,
		walkTokens: async (token) => {
			sanitizeMarkdownToken(token);
			if (token.type !== 'code') return;
			const codeToken = token as Tokens.Code;
			const language = (codeToken.lang ?? '').match(/^\S*/)?.[0] ?? '';
			const code = await staticCodeFromSource(codeToken.text.replace(/\n$/, ''), language);
			renderedCode.set(
				codeToken,
				render(StaticCode, {
					props: {
						code,
						colorScheme,
						showLineNumbers: false,
						overflow: 'wrap'
					}
				}).body.replace(/<!--[\s\S]*?-->/g, '')
			);
		}
	});
	return serverSanitizedHtml(html.trim());
}
