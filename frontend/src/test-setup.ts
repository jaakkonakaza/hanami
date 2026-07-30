import { DEFAULT_DARK_CODE_THEME, DEFAULT_LIGHT_CODE_THEME } from '$lib/settings/code-themes';

const runtimeGlobal = globalThis as typeof globalThis & Record<string, unknown>;
const svelteKitRuntime = (runtimeGlobal['__sveltekit_dev'] ??= {}) as {
	env?: Record<string, unknown>;
};

svelteKitRuntime.env ??= {};
svelteKitRuntime.env.PUBLIC_TIME_ZONE = 'Europe/Helsinki';

/**
 * Gives every browser test the stylesheet and document attributes a real page gets, so tests
 * measure production geometry. Without the attributes the theme layer in `hanami.css`, scoped to
 * `[data-theme='hanami']`, never applies and `--spacing` measures Tailwind's default 0.25rem
 * rather than the 0.22rem every user renders.
 *
 * All four vitest projects share this file, so the stylesheet is imported inside the guard: node
 * discards CSS, and a static import would make the unit project pay a full Tailwind compile for a
 * result it throws away. Importing from the setup file rather than per test file is what keeps a
 * new test from silently opting out of production styling.
 */
if (typeof document !== 'undefined') {
	await import('./app.css');
	// Webfonts load lazily on first use, so a test that renders and measures in the same tick gets
	// the fallback's metrics, and a weight that arrives mid-test reflows the DOM under a click.
	// Every weight `app.css` declares is forced here so neither can happen.
	await Promise.all(
		[
			'400 14px "DM Mono"',
			'500 14px "DM Mono"',
			'400 14px "DM Sans"',
			'500 14px "DM Sans"',
			'700 14px "DM Sans"',
			'400 14px "Space Grotesk"',
			'700 14px "Space Grotesk"'
		].map((font) => document.fonts.load(font))
	);
	await document.fonts.ready;
	const root = document.documentElement;
	root.dataset.theme = 'hanami';
	root.dataset.mode = 'light';
	root.dataset.codeThemeMode = 'light';
	root.dataset.codeLightTheme = DEFAULT_LIGHT_CODE_THEME;
	root.dataset.codeDarkTheme = DEFAULT_DARK_CODE_THEME;
}
