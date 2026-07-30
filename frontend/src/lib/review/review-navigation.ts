import type { SaveStatus } from '$lib/stores/save-status.svelte';
import { guardUnsavedNavigation, type UnsavedNavigation } from '$lib/navigation/unsaved-navigation';

type ReviewPersistence = {
	conflicted: boolean;
	saveStatus: SaveStatus;
	reloadingConflict: boolean;
	save: () => Promise<boolean>;
};

export function handleReviewNavigation(
	navigation: UnsavedNavigation,
	persistence: ReviewPersistence
): void {
	if (persistence.reloadingConflict) return;
	if (persistence.conflicted) {
		navigation.cancel();
		return;
	}
	if (persistence.saveStatus === 'unsaved') void persistence.save();
	guardUnsavedNavigation(navigation, persistence.saveStatus);
}
