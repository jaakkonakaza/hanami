<script lang="ts">
	import type { Me } from '$lib/auth/session';
	import {
		isCommentRailEnabled,
		isMarkdownModeEnabled,
		isPointerSelectionCommentCreationEnabled,
		shouldCollapseTemplateBlocks,
		type UserPreferences
	} from './preferences';
	import SettingsDialog from './SettingsDialog.svelte';
	import { createUserPreferencesState } from './user-preferences-state.svelte';
	import { untrack } from 'svelte';
	import { ThemeState, setThemeState } from '$lib/stores/theme.svelte';
	import { ToastState, setToastState } from '$lib/stores/toast.svelte';
	import { createCommentEditorPreferences } from '$lib/stores/comment-editor-preferences.svelte';

	let {
		preferences,
		me,
		onshowkeyboardshortcuts
	}: {
		preferences: UserPreferences;
		me: Me | null;
		onshowkeyboardshortcuts?: () => void;
	} = $props();
	const state = createUserPreferencesState(untrack(() => preferences));
	setThemeState(new ThemeState());
	setToastState(new ToastState());
	const commentEditorPreferences = createCommentEditorPreferences(
		isMarkdownModeEnabled(untrack(() => preferences))
	);
</script>

<output class="sr-only" data-testid="comment-rail-state"
	>{isCommentRailEnabled(state.preferences)}</output
>
<output class="sr-only" data-testid="pointer-selection-comments-state"
	>{isPointerSelectionCommentCreationEnabled(state.preferences)}</output
>
<output class="sr-only" data-testid="collapse-template-blocks-state"
	>{shouldCollapseTemplateBlocks(state.preferences)}</output
>
<output class="sr-only" data-testid="markdown-mode-state"
	>{commentEditorPreferences.markdownMode}</output
>
<SettingsDialog {me} onclose={() => {}} {onshowkeyboardshortcuts} />
