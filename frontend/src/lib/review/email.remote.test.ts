import { expect, it } from 'vitest';
import { previewFeedbackEmail, sendFeedbackEmail } from './email.remote';

/** SvelteKit puts a `query` argument in the request URL and a `command` argument
 *  in the request body. Both email functions carry the syntax-highlighted token
 *  stream of every annotated file, which is far past any server header limit. */
function transportOf(fn: unknown): string {
	return (fn as Record<string, { type: string }>)['__'].type;
}

it('carries the email payload in the request body, never in the URL', () => {
	expect(transportOf(previewFeedbackEmail)).toBe('command');
	expect(transportOf(sendFeedbackEmail)).toBe('command');
});
