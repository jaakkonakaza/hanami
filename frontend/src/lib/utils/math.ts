import type { TokenizerAndRendererExtension } from 'marked';
import { escapeHtml } from '$lib/utils/html';

export type MathDisplay = 'inline' | 'block';

export type MathSyntaxMatch = {
	index: number;
	raw: string;
	latex: string;
	display: MathDisplay;
};

function isEscaped(value: string, index: number): boolean {
	let backslashes = 0;
	for (let cursor = index - 1; cursor >= 0 && value[cursor] === '\\'; cursor -= 1) {
		backslashes += 1;
	}
	return backslashes % 2 === 1;
}

function isWordCharacter(value: string | undefined): boolean {
	return value !== undefined && /[\p{L}\p{N}]/u.test(value);
}

function blockMathAt(value: string, index: number): MathSyntaxMatch | undefined {
	if (value.slice(index, index + 2) !== '$$' || isEscaped(value, index)) return;
	for (let cursor = index + 2; cursor < value.length - 1; cursor += 1) {
		if (
			value.slice(cursor, cursor + 2) !== '$$' ||
			isEscaped(value, cursor) ||
			value.slice(index + 2, cursor).trim() === ''
		) {
			continue;
		}
		const raw = value.slice(index, cursor + 2);
		return {
			index,
			raw,
			latex: value.slice(index + 2, cursor).trim(),
			display: 'block'
		};
	}
	return undefined;
}

function inlineMathAt(value: string, index: number): MathSyntaxMatch | undefined {
	if (
		value[index] !== '$' ||
		value[index + 1] === '$' ||
		!value[index + 1] ||
		/\s/.test(value[index + 1]) ||
		isEscaped(value, index) ||
		isWordCharacter(value[index - 1])
	) {
		return;
	}
	for (let cursor = index + 1; cursor < value.length; cursor += 1) {
		if (value[cursor] !== '$' || value[cursor + 1] === '$' || isEscaped(value, cursor)) {
			continue;
		}
		const latex = value.slice(index + 1, cursor);
		if (!latex || /\s$/.test(latex) || isWordCharacter(value[cursor + 1])) return;
		return {
			index,
			raw: value.slice(index, cursor + 1),
			latex,
			display: 'inline'
		};
	}
	return undefined;
}

export function findMathSyntax(value: string): MathSyntaxMatch[] {
	const matches: MathSyntaxMatch[] = [];
	for (let index = 0; index < value.length; index += 1) {
		if (value[index] !== '$') continue;
		const match = blockMathAt(value, index) ?? inlineMathAt(value, index);
		if (!match) continue;
		matches.push(match);
		index += match.raw.length - 1;
	}
	return matches;
}

export function escapeUnescapedDollars(value: string): string {
	let escaped = '';
	let precedingBackslashes = 0;
	for (const character of value) {
		if (character === '$' && precedingBackslashes % 2 === 0) escaped += '\\';
		escaped += character;
		precedingBackslashes = character === '\\' ? precedingBackslashes + 1 : 0;
	}
	return escaped;
}

export function normalizeMathLatex(latex: string, display: MathDisplay): string {
	const trimmed = latex.trim();
	const normalized = display === 'inline' ? trimmed.replace(/\s*\n+\s*/g, ' ') : trimmed;
	return escapeUnescapedDollars(normalized);
}

export type MathRenderer = (latex: string, display: MathDisplay) => string;

const mathPlaceholder: MathRenderer = (latex, display) => {
	const tag = display === 'block' ? 'div' : 'span';
	return `<${tag} data-hanami-math="${display}" data-latex="${escapeHtml(latex)}"></${tag}>`;
};

type MathToken = {
	type: 'inlineMath' | 'blockMath';
	raw: string;
	latex: string;
};

function tokenizeInlineMath(source: string): MathToken | undefined {
	if (source[0] !== '$' || source[1] === '$' || !source[1] || /\s/.test(source[1])) return;
	const lineEnd = source.indexOf('\n');
	const limit = lineEnd < 0 ? source.length : lineEnd;
	let trailingBackslashDelimiter = -1;
	for (let index = 1; index < limit; index += 1) {
		if (source[index] !== '$' || source[index + 1] === '$') continue;
		let precedingBackslashes = 0;
		for (let cursor = index - 1; cursor >= 1 && source[cursor] === '\\'; cursor -= 1) {
			precedingBackslashes += 1;
		}
		if (precedingBackslashes % 2 === 1) {
			if (trailingBackslashDelimiter < 0) trailingBackslashDelimiter = index;
			continue;
		}
		const latex = source.slice(1, index);
		if (!latex || /\s$/.test(latex)) break;
		return { type: 'inlineMath', raw: source.slice(0, index + 1), latex };
	}
	if (trailingBackslashDelimiter > 0) {
		return {
			type: 'inlineMath',
			raw: source.slice(0, trailingBackslashDelimiter + 1),
			latex: source.slice(1, trailingBackslashDelimiter)
		};
	}
	return undefined;
}

export function mathMarkdownExtensions(
	renderMath: MathRenderer = mathPlaceholder
): TokenizerAndRendererExtension[] {
	return [
		{
			name: 'blockMath',
			level: 'block',
			start: (source) => source.indexOf('$$'),
			tokenizer(source) {
				const match = /^\$\$[ \t]*\n?([\s\S]+?)\n?\$\$(?:\n|$)/.exec(source);
				if (!match) return;
				return { type: 'blockMath', raw: match[0], latex: match[1].trim() };
			},
			renderer(token) {
				return renderMath((token as MathToken).latex, 'block');
			}
		},
		{
			name: 'inlineMath',
			level: 'inline',
			start: (source) => source.indexOf('$'),
			tokenizer(source) {
				return tokenizeInlineMath(source);
			},
			renderer(token) {
				return renderMath((token as MathToken).latex, 'inline');
			}
		}
	];
}
