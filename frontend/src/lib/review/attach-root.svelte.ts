import type { ReviewState } from './review-state.svelte';

/** Runs the review watchers outside a component and returns their teardown. */
export function attachRoot(state: ReviewState): () => void {
	return $effect.root(() => state.attach());
}
