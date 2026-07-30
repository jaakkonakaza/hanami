import { command } from '$app/server';
import { updatePreferences } from './server/preferences.server';
import { userPreferencesPatchSchema } from './preferences';

export const saveUserPreferences = command(userPreferencesPatchSchema, async (patch) => {
	await updatePreferences(patch);
});
