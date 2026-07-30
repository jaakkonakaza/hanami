import { describe, expect, it } from 'vitest';
import { AssessmentPreviewState } from './assessment-preview-state.svelte';
import { serverSanitizedHtml } from '$lib/html/sanitized-html';

describe('AssessmentPreviewState', () => {
	it('ignores a stale preview response', async () => {
		const state = new AssessmentPreviewState();
		const first = state.begin();
		const second = state.begin();

		await state.load(first, async () => ({ html: serverSanitizedHtml('old'), points: 1 }));
		expect(state.value).toBeNull();

		await state.load(second, async () => ({ html: serverSanitizedHtml('new'), points: 2 }));
		expect(state.value).toEqual({ html: 'new', points: 2 });
		expect(state.status).toBe('idle');
	});

	it('does not surface a cancelled request failure', async () => {
		const state = new AssessmentPreviewState();
		const generation = state.begin();
		state.cancel(generation);

		await state.load(generation, async () => {
			throw new Error('cancelled request');
		});

		expect(state.status).toBe('loading');
	});
});
