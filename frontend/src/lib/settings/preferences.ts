import type { DarkCodeTheme, LightCodeTheme } from '$lib/settings/code-themes';
import type { CodeThemeMode, ThemeMode } from '$lib/stores/theme.svelte';
import * as v from 'valibot';
import { positiveSafeIntegerSchema } from '$lib/http/runtime-schema';

type PreferenceFilters = Record<string, Record<string, unknown>>;

export type UserPreferences = {
	locale: 'en' | 'fi' | null;
	themeMode: ThemeMode | null;
	codeThemeMode: CodeThemeMode | null;
	lightCodeTheme: LightCodeTheme | null;
	darkCodeTheme: DarkCodeTheme | null;
	filters: PreferenceFilters;
	updatedAtMillis: number | null;
};

export type UserPreferencesPatch = Partial<
	Pick<
		UserPreferences,
		'locale' | 'themeMode' | 'codeThemeMode' | 'lightCodeTheme' | 'darkCodeTheme'
	>
> & {
	filters?: Record<string, Record<string, unknown> | null>;
};

export const EMPTY_USER_PREFERENCES: UserPreferences = {
	locale: null,
	themeMode: null,
	codeThemeMode: null,
	lightCodeTheme: null,
	darkCodeTheme: null,
	filters: {},
	updatedAtMillis: null
};

export const userPreferencesSchema = v.object({
	locale: v.nullable(v.picklist(['en', 'fi'])),
	themeMode: v.nullable(v.picklist(['light', 'dark', 'system'])),
	codeThemeMode: v.nullable(v.picklist(['light', 'dark', 'system'])),
	lightCodeTheme: v.nullable(v.picklist(['vitesse-light', 'github-light', 'catppuccin-latte'])),
	darkCodeTheme: v.nullable(v.picklist(['vitesse-black', 'github-dark', 'catppuccin-mocha'])),
	filters: v.record(v.string(), v.record(v.string(), v.unknown())),
	updatedAtMillis: v.nullable(positiveSafeIntegerSchema)
});

export const userPreferencesPatchSchema = v.object({
	locale: v.optional(v.nullable(v.picklist(['en', 'fi']))),
	themeMode: v.optional(v.nullable(v.picklist(['light', 'dark', 'system']))),
	codeThemeMode: v.optional(v.nullable(v.picklist(['light', 'dark', 'system']))),
	lightCodeTheme: v.optional(
		v.nullable(v.picklist(['vitesse-light', 'github-light', 'catppuccin-latte']))
	),
	darkCodeTheme: v.optional(
		v.nullable(v.picklist(['vitesse-black', 'github-dark', 'catppuccin-mocha']))
	),
	filters: v.optional(v.record(v.string(), v.nullable(v.record(v.string(), v.unknown()))))
});

export const preferenceScope = (surface: string): string => `filter:${surface}`;
export const coursePreferenceScope = (surface: string, courseId: number): string =>
	preferenceScope(`${surface}:${courseId}`);

export const ANNOTATION_WORKSPACE_PREFERENCE_SCOPE = preferenceScope('annotation-workspace');

export function isCommentRailEnabled(preferences: UserPreferences): boolean {
	return preferences.filters[ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]?.commentRail === true;
}

export type CommentPlacement = 'inline' | 'rail';

/**
 * Where comments sit. The rail is opt-in and additionally needs a mounted side panel, so callers
 * pass whether that panel is actually available; without it comments fall back to inline even when
 * the preference is on.
 */
export function commentPlacement(
	preferences: UserPreferences,
	railAvailable: boolean
): CommentPlacement {
	return railAvailable && isCommentRailEnabled(preferences) ? 'rail' : 'inline';
}

export function isPointerSelectionCommentCreationEnabled(preferences: UserPreferences): boolean {
	return (
		preferences.filters[ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]?.pointerSelectionComments !== false
	);
}

export function shouldCollapseTemplateBlocks(preferences: UserPreferences): boolean {
	return (
		preferences.filters[ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]?.collapseTemplateBlocks !== false
	);
}

export function isMarkdownModeEnabled(preferences: UserPreferences): boolean {
	return preferences.filters[ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]?.markdownMode === true;
}

export function filterPreference<T>(
	preferences: UserPreferences,
	scope: string,
	key: string,
	allowed: readonly T[],
	fallback: T
): T {
	const value = preferences.filters[scope]?.[key];
	return allowed.includes(value as T) ? (value as T) : fallback;
}
