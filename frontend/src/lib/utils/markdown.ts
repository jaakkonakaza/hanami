import { Marked, Renderer, type Tokens } from 'marked';
import TurndownService from 'turndown';
import {
	escapeUnescapedDollars,
	findMathSyntax,
	mathMarkdownExtensions,
	normalizeMathLatex,
	type MathDisplay
} from '$lib/utils/math';
import { escapeHtml } from '$lib/utils/html';

type TurndownNode = HTMLElement & { isBlock: boolean };

function mathMarkdown(node: Element): string {
	const display: MathDisplay =
		node.getAttribute('data-hanami-math') === 'block' ? 'block' : 'inline';
	const latex = normalizeMathLatex(node.getAttribute('data-latex') ?? '', display);
	return display === 'block' ? `\n\n$$\n${latex}\n$$\n\n` : `$${latex}$`;
}

function preserveTextMath(value: string, escapeMarkdown: (value: string) => string): string {
	const matches = findMathSyntax(value);
	if (matches.length === 0) return escapeUnescapedDollars(escapeMarkdown(value));
	const standaloneBlock =
		matches.length === 1 && matches[0].display === 'block' && value.trim() === matches[0].raw;
	let markdown = '';
	let cursor = 0;
	for (const match of matches) {
		markdown += escapeUnescapedDollars(escapeMarkdown(value.slice(cursor, match.index)));
		const latex = normalizeMathLatex(match.latex, standaloneBlock ? 'block' : 'inline');
		markdown += standaloneBlock ? `$$${latex}$$` : `$${latex}$`;
		cursor = match.index + match.raw.length;
	}
	return markdown + escapeUnescapedDollars(escapeMarkdown(value.slice(cursor)));
}

function createTurndown(parseTextMath: boolean): TurndownService {
	const service = new TurndownService({
		headingStyle: 'atx',
		codeBlockStyle: 'fenced',
		bulletListMarker: '-',
		blankReplacement: (_content, node) => {
			const element = node as TurndownNode;
			return element.hasAttribute('data-hanami-math')
				? mathMarkdown(element)
				: element.isBlock
					? '\n\n'
					: '';
		}
	});
	const escapeMarkdown = service.escape.bind(service);
	service.escape = (value) =>
		parseTextMath
			? preserveTextMath(value, escapeMarkdown)
			: escapeUnescapedDollars(escapeMarkdown(value));
	service.addRule('hanami-math', {
		filter: (node) => node.nodeType === 1 && (node as Element).hasAttribute('data-hanami-math'),
		replacement: (_content, node) => mathMarkdown(node as Element)
	});
	return service;
}

const turndown = createTurndown(false);
const textMathTurndown = createTurndown(true);

export function htmlToMarkdown(html: string, options: { parseTextMath?: boolean } = {}): string {
	let prepared = html;
	for (const tag of ['span', 'div']) {
		const emptyMathContainer = new RegExp(
			`(<${tag}\\b(?=[^>]*\\bdata-hanami-math=(["'])(?:inline|block)\\2)[^>]*>)(?=<\\/${tag}>)`,
			'gi'
		);
		prepared = prepared.replace(emptyMathContainer, '$1\u200b');
	}
	return (options.parseTextMath ? textMathTurndown : turndown).turndown(prepared);
}

export type MarkdownCode = {
	token: Tokens.Code;
	text: string;
	language: string;
	escaped: boolean;
};

function plainCode({ text, language, escaped }: MarkdownCode): string {
	const stripped = text.replace(/\n$/, '');
	const body = escaped ? stripped : escapeHtml(stripped);
	const classAttr = language ? ` class="language-${escapeHtml(language)}"` : '';
	return `<pre><code${classAttr}>${body}</code></pre>`;
}

export function createMarkdownRenderer(
	renderCode: (code: MarkdownCode) => string = plainCode
): Renderer {
	const renderer = new Renderer();
	renderer.html = ({ text }) => escapeHtml(text);
	renderer.link = ({ href, title, tokens }) => {
		const hrefAttribute = href ? ` href="${escapeHtml(href)}"` : '';
		const titleAttribute = title ? ` title="${escapeHtml(title)}"` : '';
		return `<a${hrefAttribute}${titleAttribute} rel="noopener noreferrer">${renderer.parser.parseInline(tokens)}</a>`;
	};
	renderer.code = (token) => {
		const language = (token.lang ?? '').match(/^\S*/)?.[0] ?? '';
		return renderCode({
			token,
			text: token.text,
			language,
			escaped: token.escaped === true
		});
	};
	return renderer;
}

const SAFE_URL_SCHEMES = new Set(['http', 'https', 'mailto']);

function sanitizeUrl(href: string): string {
	// oxlint-disable-next-line no-control-regex
	const normalized = href.replace(/[\s\x00-\x1f\x7f]/g, '').toLowerCase();
	const scheme = normalized.match(/^([a-z][a-z0-9+.-]*):/);
	if (scheme && !SAFE_URL_SCHEMES.has(scheme[1])) return '';
	return href;
}

export function sanitizeMarkdownToken(token: Tokens.Generic): void {
	if ((token.type === 'link' || token.type === 'image') && typeof token.href === 'string') {
		token.href = sanitizeUrl(token.href);
	}
}

export function markdownToHtml(markdown: string): string {
	const parser = new Marked({ extensions: mathMarkdownExtensions() });
	return (
		parser.parse(markdown, {
			renderer: createMarkdownRenderer(),
			gfm: true,
			async: false,
			walkTokens: sanitizeMarkdownToken
		}) as string
	).trim();
}
