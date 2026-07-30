import type { AssessmentState } from './assessment-state.svelte';

export function attachAssessmentState(state: AssessmentState): () => void {
	return $effect.root(() => state.attach());
}
