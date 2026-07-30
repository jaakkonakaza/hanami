<script lang="ts">
	import type { ComponentProps } from 'svelte';
	import { SaveStatusState, setSaveStatusState } from '$lib/stores/save-status.svelte';
	import { ToastState, setToastState } from '$lib/stores/toast.svelte';
	import { createCommentEditorPreferences } from '$lib/stores/comment-editor-preferences.svelte';
	import StudentReviewWorkspace from '$lib/review/ui/StudentReviewWorkspace.svelte';

	let props: ComponentProps<typeof StudentReviewWorkspace> = $props();
	setSaveStatusState(new SaveStatusState());
	setToastState(new ToastState());
	createCommentEditorPreferences();
</script>

<StudentReviewWorkspace {...props} />
