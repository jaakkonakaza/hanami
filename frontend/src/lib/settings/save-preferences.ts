import { saveUserPreferences } from './preferences.remote';

export function saveFilterPreferences(
	scope: string,
	values: Record<string, unknown>
): Promise<void> {
	return saveUserPreferences({ filters: { [scope]: values } });
}
