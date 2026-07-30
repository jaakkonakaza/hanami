import * as v from 'valibot';
import { readBoundedResponseText, ResponseBodyTooLargeError } from '$lib/http/bounded-response';
import { safeRequestId } from '$lib/http/request-id';

const MAX_SIGN_OUT_RESPONSE_BYTES = 4 * 1024;
const incompleteSignOutSchema = v.strictObject({
	ok: v.literal(false),
	code: v.literal('sign_out_incomplete'),
	requestId: v.pipe(
		v.string(),
		v.check((value) => safeRequestId(value) === value, 'Invalid request ID')
	)
});

export type SignOutResult = 'complete' | 'incomplete';

export async function revokeBrowserSession(
	fetcher: typeof globalThis.fetch = globalThis.fetch
): Promise<SignOutResult> {
	const response = await fetcher('/auth/token', { method: 'DELETE' });
	if (response.ok) return 'complete';
	if (response.status !== 503) throw new Error('Sign-out failed');
	if (!response.headers.get('content-type')?.toLowerCase().includes('application/json')) {
		throw new Error('Sign-out returned an invalid response');
	}
	if (!response.body) throw new Error('Sign-out returned an empty response');

	let source: string;
	try {
		source = await readBoundedResponseText(response, MAX_SIGN_OUT_RESPONSE_BYTES, true);
	} catch (error) {
		if (error instanceof ResponseBodyTooLargeError) {
			throw new Error('Sign-out returned an oversized response', { cause: error });
		}
		throw new Error('Sign-out returned malformed JSON', { cause: error });
	}

	let value: unknown;
	try {
		value = JSON.parse(source);
	} catch {
		throw new Error('Sign-out returned malformed JSON');
	}
	v.parse(incompleteSignOutSchema, value);
	return 'incomplete';
}
