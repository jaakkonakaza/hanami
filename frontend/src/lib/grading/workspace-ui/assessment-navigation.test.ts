import { describe, expect, it, vi } from 'vitest';
import type { SaveState } from './assessment-state.svelte';
import { handleAssessmentNavigation } from './assessment-navigation';

const assessment = (saveState: SaveState) => ({
	saveState,
	flush: vi.fn(async () => true)
});

describe('handleAssessmentNavigation', () => {
	it('flushes before an in-app navigation', () => {
		const state = assessment('unsaved');
		const cancel = vi.fn();

		handleAssessmentNavigation({ willUnload: false, cancel }, state);

		expect(cancel).not.toHaveBeenCalled();
		expect(state.flush).toHaveBeenCalledOnce();
	});

	it('blocks in-app navigation after a conflict', () => {
		const state = assessment('conflict');
		const cancel = vi.fn();

		handleAssessmentNavigation({ willUnload: false, cancel }, state);

		expect(cancel).toHaveBeenCalledOnce();
		expect(state.flush).not.toHaveBeenCalled();
	});
});
