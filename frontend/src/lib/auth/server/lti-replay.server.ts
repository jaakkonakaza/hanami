import type { FetchContext } from '$lib/server/backend';
import {
	backendOperation,
	backendResponseError,
	createBackendServiceClient
} from '$lib/server/backend-client';
import { postLtiNonces } from '$lib/server/generated/backend-api';

export type LtiNonceResult = 'accepted' | 'invalid' | 'replayed';

export async function consumeLtiNonce(
	ctx: Pick<FetchContext, 'fetch' | 'requestId' | 'signal'>,
	consumerKey: string,
	nonce: string,
	timestampSeconds: number
): Promise<LtiNonceResult> {
	const { response, error } = await backendOperation(
		postLtiNonces({
			client: createBackendServiceClient(ctx),
			body: { consumerKey, nonce, timestampSeconds }
		})
	);
	if (response.status === 204) return 'accepted';
	if (response.status === 400) return 'invalid';
	if (response.status === 409) return 'replayed';
	throw backendResponseError(error, response);
}
