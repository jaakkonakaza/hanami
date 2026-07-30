<script lang="ts">
	import { SaveStatusState, setSaveStatusState } from '$lib/stores/save-status.svelte';
	import { ThemeState, setThemeState } from '$lib/stores/theme.svelte';
	import { ToastState, setToastState } from '$lib/stores/toast.svelte';
	import { createCommentEditorPreferences } from '$lib/stores/comment-editor-preferences.svelte';
	import { createUserPreferencesState } from '$lib/settings/user-preferences-state.svelte';
	import { untrack } from 'svelte';
	import AppShell from '$lib/workspace/AppShell.svelte';
	import Page from './+page.svelte';
	import type { PageData } from './$types';

	let { data, markdownMode = false }: { data: PageData; markdownMode?: boolean } = $props();
	setSaveStatusState(new SaveStatusState());
	setThemeState(new ThemeState());
	setToastState(new ToastState());
	createCommentEditorPreferences(untrack(() => markdownMode));
	createUserPreferencesState(untrack(() => data.preferences));
</script>

<AppShell>
	<Page {data} />
</AppShell>
