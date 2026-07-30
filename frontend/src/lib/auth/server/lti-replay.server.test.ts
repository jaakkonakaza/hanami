import { describe, expect, it } from 'vitest';
import { testFetch, testRequestContext } from '$lib/server/test-fixtures';
import { consumeLtiNonce } from './lti-replay.server';

describe('LTI nonce replay transport', () => {
	it('maps an unexpected successful status to a gateway contract failure', async () => {
		await expect(
			consumeLtiNonce(
				{
					fetch: testFetch(async () =>
						Response.json({ unexpected: true }, { headers: { 'X-Request-ID': 'nonce-request' } })
					),
					...testRequestContext()
				},
				'consumer-key',
				'nonce',
				1_752_600_000
			)
		).rejects.toMatchObject({
			status: 502,
			body: { code: 'invalid_backend_response', requestId: 'nonce-request' }
		});
	});
});
