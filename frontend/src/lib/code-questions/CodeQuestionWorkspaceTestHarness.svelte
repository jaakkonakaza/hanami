<script lang="ts">
	import { untrack, type ComponentProps } from 'svelte';
	import { SaveStatusState, setSaveStatusState } from '$lib/stores/save-status.svelte';
	import CodeQuestionWorkspace from './CodeQuestionWorkspace.svelte';
	import { createUserPreferencesState } from '$lib/settings/user-preferences-state.svelte';
	import {
		ANNOTATION_WORKSPACE_PREFERENCE_SCOPE,
		EMPTY_USER_PREFERENCES
	} from '$lib/settings/preferences';

	let {
		course,
		detail,
		initialFile,
		aplusUrl,
		services,
		commentRail = false
	}: ComponentProps<typeof CodeQuestionWorkspace> & { commentRail?: boolean } = $props();
	const saveStatus = new SaveStatusState();
	setSaveStatusState(saveStatus);
	createUserPreferencesState({
		...EMPTY_USER_PREFERENCES,
		filters: untrack(() => commentRail)
			? { [ANNOTATION_WORKSPACE_PREFERENCE_SCOPE]: { commentRail: true } }
			: {}
	});
</script>

<CodeQuestionWorkspace {course} {detail} {initialFile} {aplusUrl} {services} />
<span hidden data-testid="save-status">{saveStatus.value}</span>
