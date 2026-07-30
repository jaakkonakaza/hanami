<script lang="ts">
	import { untrack, type ComponentProps } from 'svelte';
	import { SaveStatusState, setSaveStatusState } from '$lib/stores/save-status.svelte';
	import GradingWorkspace from './GradingWorkspace.svelte';
	import { createUserPreferencesState } from '$lib/settings/user-preferences-state.svelte';
	import {
		ANNOTATION_WORKSPACE_PREFERENCE_SCOPE,
		EMPTY_USER_PREFERENCES
	} from '$lib/settings/preferences';

	let {
		commentRail = false,
		...props
	}: ComponentProps<typeof GradingWorkspace> & {
		commentRail?: boolean;
	} = $props();
	setSaveStatusState(new SaveStatusState());
	createUserPreferencesState({
		...EMPTY_USER_PREFERENCES,
		filters: untrack(() => commentRail)
			? { [ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { commentRail: true } }
			: {}
	});
</script>

<GradingWorkspace {...props} />
