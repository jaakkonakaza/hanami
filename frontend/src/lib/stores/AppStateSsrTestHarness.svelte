<script lang="ts">
	import { untrack } from 'svelte';
	import { createCommentEditorPreferences } from './comment-editor-preferences.svelte';
	import { SaveStatusState, setSaveStatusState, type SaveStatus } from './save-status.svelte';
	import { ThemeState, setThemeState, type ThemeMode } from './theme.svelte';
	import { ToastState, setToastState } from './toast.svelte';

	let { save, mode, markdownMode }: { save: SaveStatus; mode: ThemeMode; markdownMode: boolean } =
		$props();
	const commentEditorPreferences = createCommentEditorPreferences(untrack(() => markdownMode));
	const saveStatus = setSaveStatusState(new SaveStatusState());
	const theme = setThemeState(new ThemeState());
	setToastState(new ToastState());
	saveStatus.value = untrack(() => save);
	theme.mode = untrack(() => mode);
</script>

<output>{saveStatus.value}:{theme.mode}:{commentEditorPreferences.markdownMode}</output>
