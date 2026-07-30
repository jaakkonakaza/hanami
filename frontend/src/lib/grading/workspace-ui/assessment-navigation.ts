import type { SaveState } from './assessment-state.svelte';
import { guardUnsavedNavigation, type UnsavedNavigation } from '$lib/navigation/unsaved-navigation';

type Assessment = {
	saveState: SaveState;
	flush: () => Promise<boolean>;
};

export function handleAssessmentNavigation(
	navigation: UnsavedNavigation,
	assessment: Assessment
): void {
	if (assessment.saveState === 'conflict') {
		navigation.cancel();
		return;
	}
	if (guardUnsavedNavigation(navigation, assessment.saveState)) return;
	void assessment.flush();
}
