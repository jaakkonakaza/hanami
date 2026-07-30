import { expect, it } from 'vitest';
import { previewAssessment } from './grading.remote';

/** SvelteKit puts a `query` argument in the request URL and a `command` argument in the request
 *  body. This payload carries every rubric selection's free text and the SARIF annotations of every
 *  file, which can run past a server's header limit. */
function transportOf(fn: unknown): string {
	return (fn as Record<string, { type: string }>)['__'].type;
}

it('carries the assessment preview payload in the request body, never in the URL', () => {
	expect(transportOf(previewAssessment)).toBe('command');
});
