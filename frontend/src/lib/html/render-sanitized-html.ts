import { highlightCodeHtml } from '$lib/utils/lowlight';
import { renderMathHtml } from '$lib/utils/render-math';
import { trustedHighlightedHtml, type SanitizedHtml } from './sanitized-html';

function decodeHtml(value: string): string {
	return value
		.replaceAll('&lt;', '<')
		.replaceAll('&gt;', '>')
		.replaceAll('&quot;', '"')
		.replaceAll('&#39;', "'")
		.replaceAll('&amp;', '&');
}

export function renderSanitizedHtml(
	html: SanitizedHtml,
	highlightLanguages: readonly string[] = []
): SanitizedHtml {
	const withMath = html.replace(
		/<(span|div)\b(?=[^>]*\bdata-hanami-math="(inline|block)")(?=[^>]*\bdata-latex="([^"]*)")[^>]*><\/\1>/gi,
		(_match, _tag: string, display: 'inline' | 'block', latex: string) =>
			renderMathHtml(decodeHtml(latex), display)
	);
	return trustedHighlightedHtml(
		withMath.replace(
			/<pre><code(?: class="language-([^"]*)")?>([\s\S]*?)<\/code><\/pre>/gi,
			(_match, language: string | undefined, code: string) => {
				const decodedLanguage = decodeHtml(language ?? '').toLowerCase();
				const normalizedLanguage = /^[\w+-]+$/.test(decodedLanguage) ? decodedLanguage : '';
				const className = normalizedLanguage ? ` class="language-${normalizedLanguage} hljs"` : '';
				return `<pre><code${className}>${highlightCodeHtml(
					decodeHtml(code),
					normalizedLanguage,
					highlightLanguages
				)}</code></pre>`;
			}
		)
	);
}
