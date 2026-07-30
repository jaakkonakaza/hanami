import * as v from 'valibot';
import { readBoundedResponseText, ResponseBodyTooLargeError } from '$lib/http/bounded-response';

const MAX_SIGNIN_RESPONSE_BYTES = 4 * 1024;
const signinSuccessSchema = v.object({
	ok: v.literal(true),
	redirect: v.optional(v.string())
});

export type SigninSuccess = v.InferOutput<typeof signinSuccessSchema>;

export async function parseSigninSuccess(response: Response): Promise<SigninSuccess> {
	if (!response.headers.get('content-type')?.toLowerCase().includes('application/json')) {
		throw new Error('Sign-in returned an invalid response');
	}
	if (!response.body) throw new Error('Sign-in returned an empty response');
	let source: string;
	try {
		source = await readBoundedResponseText(response, MAX_SIGNIN_RESPONSE_BYTES, true);
	} catch (error) {
		if (error instanceof ResponseBodyTooLargeError) {
			throw new Error('Sign-in returned an oversized response', { cause: error });
		}
		throw new Error('Sign-in returned malformed JSON', { cause: error });
	}
	let value: unknown;
	try {
		value = JSON.parse(source);
	} catch {
		throw new Error('Sign-in returned malformed JSON');
	}
	return v.parse(signinSuccessSchema, value);
}
