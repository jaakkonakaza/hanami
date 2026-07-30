import { getContext, setContext } from 'svelte';
import type { UserPreferences } from './preferences';

const USER_PREFERENCES_STATE = Symbol('user-preferences-state');

export class UserPreferencesState {
	preferences = $state<UserPreferences>() as UserPreferences;

	constructor(preferences: UserPreferences) {
		this.preferences = preferences;
	}

	replacePreferences(preferences: UserPreferences) {
		this.preferences = preferences;
	}

	setFilterScope(scope: string, values: Record<string, unknown>) {
		this.preferences = {
			...this.preferences,
			filters: { ...this.preferences.filters, [scope]: values }
		};
	}
}

export function createUserPreferencesState(value: UserPreferences): UserPreferencesState {
	return setContext(USER_PREFERENCES_STATE, new UserPreferencesState(value));
}

export function getUserPreferencesState(): UserPreferencesState | null {
	return getContext<UserPreferencesState | undefined>(USER_PREFERENCES_STATE) ?? null;
}
