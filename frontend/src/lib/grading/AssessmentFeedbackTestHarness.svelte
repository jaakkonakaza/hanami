<script lang="ts">
	import AssessmentFeedback from './AssessmentFeedback.svelte';
	import type { AssessmentFeedbackView } from './assessment-feedback';
	import {
		ANNOTATION_WORKSPACE_PREFERENCE_SCOPE,
		EMPTY_USER_PREFERENCES
	} from '$lib/settings/preferences';
	import { createUserPreferencesState } from '$lib/settings/user-preferences-state.svelte';
	import { untrack } from 'svelte';

	let {
		view,
		commentRail = false
	}: {
		view: AssessmentFeedbackView;
		commentRail?: boolean;
	} = $props();

	createUserPreferencesState({
		...EMPTY_USER_PREFERENCES,
		filters: untrack(() => commentRail)
			? { [ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { commentRail: true } }
			: {}
	});
</script>

<AssessmentFeedback {view} />
