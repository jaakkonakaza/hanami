import 'katex/dist/katex.min.css';
import { renderToString, type KatexOptions } from 'katex';
import { m } from '$lib/paraglide/messages';
import { escapeHtml } from '$lib/utils/html';
import type { MathDisplay, MathRenderer } from './math';

export function renderMathHtml(
	latex: string,
	display: MathDisplay,
	output: KatexOptions['output'] = 'htmlAndMathml'
): string {
	const rendered = renderToString(latex, {
		displayMode: display === 'block',
		output,
		throwOnError: false,
		trust: false,
		strict: 'error'
	});
	const tag = display === 'block' ? 'div' : 'span';
	return `<${tag} data-hanami-math="${display}" data-latex="${escapeHtml(latex)}" class="hanami-math hanami-math-${display}" role="math" aria-label="${escapeHtml(m.math_accessible_label({ latex }))}">${rendered}</${tag}>`;
}

export const mathRenderer =
	(output: KatexOptions['output']): MathRenderer =>
	(latex, display) =>
		renderMathHtml(latex, display, output);
