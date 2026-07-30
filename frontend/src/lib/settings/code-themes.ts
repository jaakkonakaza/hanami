const LIGHT_CODE_THEME_IDS = ['vitesse-light', 'github-light', 'catppuccin-latte'] as const;
const DARK_CODE_THEME_IDS = ['vitesse-black', 'github-dark', 'catppuccin-mocha'] as const;

export type LightCodeTheme = (typeof LIGHT_CODE_THEME_IDS)[number];
export type DarkCodeTheme = (typeof DARK_CODE_THEME_IDS)[number];

export const DEFAULT_LIGHT_CODE_THEME: LightCodeTheme = 'vitesse-light';
export const DEFAULT_DARK_CODE_THEME: DarkCodeTheme = 'vitesse-black';

export function isLightCodeTheme(value: string | undefined): value is LightCodeTheme {
	return LIGHT_CODE_THEME_IDS.some((theme) => theme === value);
}

export function isDarkCodeTheme(value: string | undefined): value is DarkCodeTheme {
	return DARK_CODE_THEME_IDS.some((theme) => theme === value);
}

export const LIGHT_CODE_THEMES: ReadonlyArray<{ value: LightCodeTheme; label: string }> = [
	{ value: 'vitesse-light', label: 'Vitesse' },
	{ value: 'github-light', label: 'GitHub' },
	{ value: 'catppuccin-latte', label: 'Catppuccin' }
];

export const DARK_CODE_THEMES: ReadonlyArray<{ value: DarkCodeTheme; label: string }> = [
	{ value: 'vitesse-black', label: 'Vitesse' },
	{ value: 'github-dark', label: 'GitHub' },
	{ value: 'catppuccin-mocha', label: 'Catppuccin' }
];
