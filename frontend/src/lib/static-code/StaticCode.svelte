<script lang="ts">
	import type { StaticCodeBlock } from './model';
	import { readableOn } from './readable-color';

	let {
		code,
		colorScheme = 'light-dark',
		themeAware = false,
		showLineNumbers = true,
		overflow = 'clip',
		highlight = { light: '#fef9c3', dark: '#4b460d' }
	}: {
		code: StaticCodeBlock;
		colorScheme?: 'email' | 'light-dark';
		themeAware?: boolean;
		showLineNumbers?: boolean;
		overflow?: 'clip' | 'scroll' | 'wrap';
		highlight?: { light: string; dark: string };
	} = $props();

	const id = $props.id();
	/** Svelte would treat a literal `style` tag as this component's stylesheet, not as markup. */
	const styleElement = 'style';
	const mono = 'ui-monospace,SFMono-Regular,Menlo,Consolas,monospace';
	/** A compact line box keeps consecutive annotation highlights visually connected. */
	const lineHeight = 1.32143;
	/**
	 * A highlight paints over a glyph's content area, which is shorter than the row, so consecutive
	 * highlighted lines would show an unhighlighted stripe between them. Vertical padding on an inline
	 * box paints without moving anything, and it is sized for the shortest font an email client is
	 * likely to substitute; on a taller font the rows overlap instead, which is invisible because the
	 * highlight is opaque.
	 */
	const highlightPadding = '0.1em';

	/**
	 * A syntax theme picks its colours against the editor background, not against an annotation
	 * highlight, so its dimmest tokens can disappear once one sits behind them.
	 */
	const tokenColor = (color: string | null, fallback: string, background: string, lit: boolean) =>
		lit ? readableOn(color ?? fallback, background, fallback) : (color ?? fallback);
	const foreground = { light: '#393a34', dark: '#dbd7ca' };
	const gutter = { light: '#52525b', dark: '#a1a1aa' };
	const whitespace = $derived(overflow === 'wrap' ? 'pre-wrap' : 'pre');
	const containerOverflow = $derived(
		overflow === 'scroll' ? 'auto' : overflow === 'clip' ? 'hidden' : 'visible'
	);
	const containerStyle = $derived(
		colorScheme === 'email'
			? `overflow-x:${containerOverflow}; border:1px solid #e4e4e7; border-radius:10px; background:#fafafa; padding:8px 0;`
			: `overflow-x:${containerOverflow}; border:1px solid light-dark(#e4e4e7,#3f3f46); border-radius:10px; background:light-dark(#fafafa,#101010); padding:8px 0;`
	);

	type Paint = {
		vitesseLight: string;
		vitesseDark: string;
		githubLight: string;
		githubDark: string;
		catppuccinLatte: string;
		catppuccinMocha: string;
		lit: boolean;
	};

	const paintFor = (token: StaticCodeBlock['lines'][number]['tokens'][number]): Paint => ({
		vitesseLight: tokenColor(token.color, foreground.light, highlight.light, token.highlighted),
		vitesseDark: tokenColor(token.colorDark, foreground.dark, highlight.dark, token.highlighted),
		githubLight: tokenColor(
			token.colorGithubLight ?? token.color,
			foreground.light,
			highlight.light,
			token.highlighted
		),
		githubDark: tokenColor(
			token.colorGithubDark ?? token.colorDark,
			foreground.dark,
			highlight.dark,
			token.highlighted
		),
		catppuccinLatte: tokenColor(
			token.colorCatppuccinLatte ?? token.color,
			foreground.light,
			highlight.light,
			token.highlighted
		),
		catppuccinMocha: tokenColor(
			token.colorCatppuccinMocha ?? token.colorDark,
			foreground.dark,
			highlight.dark,
			token.highlighted
		),
		lit: token.highlighted
	});

	const paintKey = (paint: Paint): string =>
		[
			paint.vitesseLight,
			paint.vitesseDark,
			paint.githubLight,
			paint.githubDark,
			paint.catppuccinLatte,
			paint.catppuccinMocha,
			paint.lit
		].join(' ');

	/**
	 * One entry per distinct appearance rather than a style attribute per token. A file repeats a
	 * handful of colours across hundreds of tokens, so this is most of the rendered bytes.
	 */
	const palette = $derived.by(() => {
		const index: Record<string, number> = {};
		const paints: Paint[] = [];
		for (const line of code.lines) {
			for (const token of line.tokens) {
				const paint = paintFor(token);
				const key = paintKey(paint);
				if (index[key] === undefined) {
					index[key] = paints.length;
					paints.push(paint);
				}
			}
		}
		return { index, paints };
	});

	const paintOf = (token: StaticCodeBlock['lines'][number]['tokens'][number]) =>
		palette.index[paintKey(paintFor(token))];

	/**
	 * A+ keeps safe inline styles but removes this component's scoped style element. The compact
	 * stylesheet remains the primary app rendering path; these declarations preserve syntax and
	 * annotation colours when the block is embedded in upstream feedback.
	 */
	const portableTokenStyle = (
		token: StaticCodeBlock['lines'][number]['tokens'][number]
	): string | undefined => {
		if (colorScheme === 'email' || themeAware) return undefined;
		const paint = palette.paints[paintOf(token)];
		return [
			`color:light-dark(${paint.vitesseLight},${paint.vitesseDark})`,
			paint.lit
				? `background-color:light-dark(${highlight.light},${highlight.dark});padding:0.1em 0`
				: ''
		]
			.filter(Boolean)
			.join(';');
	};

	/**
	 * The in-app view has its own light and dark toggle, so its colours resolve through `light-dark`
	 * against the page's colour scheme. An email has no toggle and no `color-scheme`, so its dark
	 * colours go behind a preference query instead.
	 */
	const stylesheet = $derived.by(() => {
		const scope = `[data-static-code="${id}"]`;
		const fill = (paint: Paint, dark: boolean) =>
			paint.lit
				? `background-color:${dark ? highlight.dark : highlight.light};${dark ? '' : `padding-block:${highlightPadding};`}`
				: '';
		const rules = (selector: string, color: keyof Omit<Paint, 'lit'>, dark: boolean) =>
			palette.paints
				.map(
					(paint, at) =>
						`${selector} ${scope} [data-t="${at}"]{color:${paint[color]};${fill(paint, dark)}}`
				)
				.join('');
		if (colorScheme === 'email') {
			const light = palette.paints
				.map(
					(paint, at) =>
						`${scope} [data-t="${at}"]{color:${paint.vitesseLight};${fill(paint, false)}}`
				)
				.join('');
			const dark = palette.paints
				.map(
					(paint, at) =>
						`${scope} [data-t="${at}"]{color:${paint.vitesseDark};${fill(paint, true)}}`
				)
				.join('');
			return `${light}@media (prefers-color-scheme: dark){${dark}}`;
		}
		const fallback = palette.paints
			.map(
				(paint, at) =>
					`${scope} [data-t="${at}"]{color:light-dark(${paint.vitesseLight},${paint.vitesseDark});${paint.lit ? `background-color:light-dark(${highlight.light},${highlight.dark});padding-block:${highlightPadding};` : ''}}`
			)
			.join('');
		return [
			fallback,
			rules(`[data-code-theme="vitesse-light"]`, 'vitesseLight', false),
			rules(`[data-code-theme="vitesse-black"]`, 'vitesseDark', true),
			rules(`[data-code-theme="github-light"]`, 'githubLight', false),
			rules(`[data-code-theme="github-dark"]`, 'githubDark', true),
			rules(`[data-code-theme="catppuccin-latte"]`, 'catppuccinLatte', false),
			rules(`[data-code-theme="catppuccin-mocha"]`, 'catppuccinMocha', true)
		].join('');
	});
</script>

<div
	data-static-code={id}
	style={containerStyle}
	class={colorScheme === 'email' ? 'my-0 dark:border-surface-700 dark:bg-surface-950' : ''}
>
	<svelte:element this={styleElement}>{stylesheet}</svelte:element>
	{#each code.lines as line, lineIndex (`${line.line}-${lineIndex}`)}<span
			data-static-code-line
			style={`display:block; margin:0; padding:0; font:12px/${lineHeight} ${mono}; white-space:${whitespace};${overflow === 'wrap' ? ' overflow-wrap:anywhere;' : ''}`}
		>
			{#if showLineNumbers}
				{#if colorScheme === 'email'}
					<span
						style={`display:inline-block; width:2.5em; margin-right:12px; color:${gutter.light}; text-align:right;`}
						class={`dark:text-[${gutter.dark}]`}>{line.line}</span
					>
				{:else}
					<span
						style={`display:inline-block; width:2.5em; margin-right:12px; color:light-dark(${gutter.light},${gutter.dark}); text-align:right;`}
						>{line.line}</span
					>
				{/if}
			{/if}{#each line.tokens as token, index (index)}<span
					data-t={paintOf(token)}
					style={portableTokenStyle(token)}>{token.text}</span
				>{/each}
		</span>{/each}
</div>
