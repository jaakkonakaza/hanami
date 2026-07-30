/** The at-rule a dark variant has to sit inside to be conditional on the reader's preference. */
const DARK_QUERY = '@media (prefers-color-scheme: dark)';

/** The class prefix `@better-svelte-email` gives a rule it could not inline, one per `dark:` variant. */
const DARK_CLASS = '.dark_';

/**
 * Splits a stylesheet into top-level blocks, keeping each block's text intact. The input is generated
 * by Tailwind, so it has no strings or comments containing braces.
 */
function topLevelBlocks(css: string): string[] {
	const blocks: string[] = [];
	let depth = 0;
	let start = 0;
	for (let index = 0; index < css.length; index += 1) {
		if (css[index] === '{') depth += 1;
		else if (css[index] === '}') {
			depth -= 1;
			if (depth === 0) {
				blocks.push(css.slice(start, index + 1));
				start = index + 1;
			}
		}
	}
	const tail = css.slice(start);
	if (tail.trim()) blocks.push(tail);
	return blocks;
}

/**
 * Puts every bare dark-variant rule back inside a `prefers-color-scheme` query.
 *
 * `@better-svelte-email` copies a rule it cannot inline without the at-rule wrapping it. Tailwind 4.3.2,
 * which the library bundles, nests the media query inside the rule, so the copy keeps it; 4.3.3, which
 * this app resolves, emits the media query as the rule's parent, so the copy loses it and the dark
 * declaration applies to every reader. The rules carry `!important`, so they beat the inline light
 * styles and a light-mode reader gets dark backgrounds under dark text.
 *
 * Rules that already sit inside an at-rule are left alone, which is what makes this a no-op under the
 * version that behaves.
 */
export function restoreDarkModeQuery(css: string): string {
	const blocks = topLevelBlocks(css);
	const dark = blocks.filter(
		(block) => !block.trimStart().startsWith('@') && block.includes(DARK_CLASS)
	);
	if (dark.length === 0) return css;

	const rest = blocks.filter((block) => !dark.includes(block));
	return `${rest.join('')}\n${DARK_QUERY} {\n${dark.join('')}\n}\n`;
}

/** Applies {@link restoreDarkModeQuery} to every `<style>` element in a rendered document. */
export function restoreDarkMode(html: string): string {
	return html.replace(
		/(<style[^>]*>)([\s\S]*?)(<\/style>)/g,
		(_, open: string, css: string, close: string) => `${open}${restoreDarkModeQuery(css)}${close}`
	);
}
