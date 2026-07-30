import { htmlToMarkdown, markdownToHtml } from '$lib/utils/markdown';

declare const sanitizedHtmlBrand: unique symbol;

export type SanitizedHtml = string & { readonly [sanitizedHtmlBrand]: true };

export function sanitizeEditorHtml(value: string): SanitizedHtml {
	const underlineOpen = '\uE000';
	const underlineClose = '\uE001';
	const inert = value
		.replace(/<(script|style|iframe|object|embed|svg)\b[^>]*>[\s\S]*?<\/\1\s*>/gi, '')
		.replace(/<(img|input|source|video|audio)\b[^>]*>/gi, '')
		.replace(/<u\b[^>]*>/gi, underlineOpen)
		.replace(/<\/u\s*>/gi, underlineClose);
	return markdownToHtml(htmlToMarkdown(inert, { parseTextMath: true }))
		.replaceAll(underlineOpen, '<u>')
		.replaceAll(underlineClose, '</u>') as SanitizedHtml;
}

export function trustedEditorOutputHtml(value: string): SanitizedHtml {
	return value as SanitizedHtml;
}

export function trustedHighlightedHtml(value: string): SanitizedHtml {
	return value as SanitizedHtml;
}

export function trustedStaticHtml(value: string): SanitizedHtml {
	return value as SanitizedHtml;
}

export function serverSanitizedHtml(value: string): SanitizedHtml {
	return value as SanitizedHtml;
}
