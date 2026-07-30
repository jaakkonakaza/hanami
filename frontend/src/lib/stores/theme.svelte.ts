import { browser } from '$app/env';
import { createContext } from 'svelte';
import {
	DEFAULT_DARK_CODE_THEME,
	DEFAULT_LIGHT_CODE_THEME,
	isDarkCodeTheme,
	isLightCodeTheme,
	type DarkCodeTheme,
	type LightCodeTheme
} from '$lib/settings/code-themes';

export type { DarkCodeTheme, LightCodeTheme } from '$lib/settings/code-themes';

export type ThemeMode = 'light' | 'dark' | 'system';
export type CodeThemeMode = ThemeMode;

function readCookie(): ThemeMode {
	const value = document.cookie.match(/(?:^|; )theme=(light|dark)/)?.[1];
	return value === 'light' || value === 'dark' ? value : 'system';
}

function readCodeThemeMode(): CodeThemeMode {
	const value = document.cookie.match(/(?:^|; )code-theme-mode=(light|dark|system)/)?.[1];
	return value === 'light' || value === 'dark' || value === 'system' ? value : 'system';
}

function readLightCodeTheme(): LightCodeTheme {
	const value = document.cookie.match(/(?:^|; )code-light-theme=([^;]+)/)?.[1];
	return isLightCodeTheme(value) ? value : DEFAULT_LIGHT_CODE_THEME;
}

function readDarkCodeTheme(): DarkCodeTheme {
	const value = document.cookie.match(/(?:^|; )code-dark-theme=([^;]+)/)?.[1];
	return isDarkCodeTheme(value) ? value : DEFAULT_DARK_CODE_THEME;
}

export class ThemeState {
	mode: ThemeMode = $state(browser ? readCookie() : 'system');
	effectiveMode: 'light' | 'dark' = $state('light');
	codeMode: CodeThemeMode = $state(browser ? readCodeThemeMode() : 'system');
	lightCodeTheme: LightCodeTheme = $state(
		browser ? readLightCodeTheme() : DEFAULT_LIGHT_CODE_THEME
	);
	darkCodeTheme: DarkCodeTheme = $state(browser ? readDarkCodeTheme() : DEFAULT_DARK_CODE_THEME);

	readonly #media = browser ? window.matchMedia('(prefers-color-scheme: dark)') : null;
	readonly #handleMediaChange = () => {
		if (this.mode === 'system' || this.codeMode === 'system') this.#apply();
	};

	constructor() {
		this.#media?.addEventListener('change', this.#handleMediaChange);
		this.#apply();
	}

	setMode(value: ThemeMode): void {
		this.mode = value;
		document.cookie = `theme=${value}; path=/; max-age=31536000; samesite=lax`;
		this.#apply();
	}

	setCodeMode(value: CodeThemeMode): void {
		this.codeMode = value;
		document.cookie = `code-theme-mode=${value}; path=/; max-age=31536000; samesite=lax`;
		document.documentElement.dataset.codeThemeMode = value;
		this.#applyCodeTheme();
	}

	setLightCodeTheme(value: LightCodeTheme): void {
		this.lightCodeTheme = value;
		document.cookie = `code-light-theme=${value}; path=/; max-age=31536000; samesite=lax`;
		document.documentElement.dataset.codeLightTheme = value;
		this.#applyCodeTheme();
	}

	setDarkCodeTheme(value: DarkCodeTheme): void {
		this.darkCodeTheme = value;
		document.cookie = `code-dark-theme=${value}; path=/; max-age=31536000; samesite=lax`;
		document.documentElement.dataset.codeDarkTheme = value;
		this.#applyCodeTheme();
	}

	dispose(): void {
		this.#media?.removeEventListener('change', this.#handleMediaChange);
	}

	#applyCodeTheme(): void {
		if (!this.#media) return;
		const dark = this.codeMode === 'dark' || (this.codeMode === 'system' && this.#media.matches);
		document.documentElement.dataset.codeTheme = dark ? this.darkCodeTheme : this.lightCodeTheme;
	}

	#apply(): void {
		if (!this.#media) return;
		const dark = this.mode === 'dark' || (this.mode === 'system' && this.#media.matches);
		this.effectiveMode = dark ? 'dark' : 'light';
		document.documentElement.dataset.mode = this.effectiveMode;
		this.#applyCodeTheme();
	}
}

const [getThemeState, setThemeState] = createContext<ThemeState>();

export { getThemeState, setThemeState };
