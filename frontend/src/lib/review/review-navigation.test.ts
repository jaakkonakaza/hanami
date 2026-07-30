import { describe, expect, it, vi } from 'vitest';
import type { SaveStatus } from '$lib/stores/save-status.svelte';
import { handleReviewNavigation } from './review-navigation';

const persistence = (saveStatus: SaveStatus, conflicted = false, reloadingConflict = false) => ({
	saveStatus,
	conflicted,
	reloadingConflict,
	save: vi.fn(async () => true)
});

describe('handleReviewNavigation', () => {
	it.each([true, false])('blocks conflict navigation when willUnload is %s', (willUnload) => {
		const state = persistence('conflict', true);
		const cancel = vi.fn();

		handleReviewNavigation({ willUnload, cancel }, state);

		expect(cancel).toHaveBeenCalledOnce();
		expect(state.save).not.toHaveBeenCalled();
	});

	it('allows the explicit conflict reload', () => {
		const state = persistence('conflict', true, true);
		const cancel = vi.fn();

		handleReviewNavigation({ willUnload: true, cancel }, state);

		expect(cancel).not.toHaveBeenCalled();
		expect(state.save).not.toHaveBeenCalled();
	});

	it('starts an unsaved save before in-app navigation', () => {
		const state = persistence('unsaved');
		const cancel = vi.fn();

		handleReviewNavigation({ willUnload: false, cancel }, state);

		expect(state.save).toHaveBeenCalledOnce();
		expect(cancel).not.toHaveBeenCalled();
	});

	it('allows navigation without persistence work when the document is saved', () => {
		const state = persistence('saved');
		const cancel = vi.fn();

		handleReviewNavigation({ willUnload: true, cancel }, state);

		expect(state.save).not.toHaveBeenCalled();
		expect(cancel).not.toHaveBeenCalled();
	});
});
