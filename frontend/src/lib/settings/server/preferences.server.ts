import { userPreferencesSchema, type UserPreferencesPatch } from '../preferences';
import { requestContext } from '$lib/server/backend';
import {
	backendOperation,
	backendResponseError,
	createBackendClient,
	validateBackendData
} from '$lib/server/backend-client';
import * as v from 'valibot';
import { patchPreferences } from '$lib/server/generated/backend-api';

export async function updatePreferences(patch: UserPreferencesPatch): Promise<void> {
	const { data, error, response } = await backendOperation(
		patchPreferences({
			client: createBackendClient(requestContext()),
			body: patch
		})
	);
	if (!data) throw backendResponseError(error, response);
	validateBackendData(response, () => v.parse(userPreferencesSchema, data));
}
