<script lang="ts">
	import { untrack } from 'svelte';
	import { createCommentEditorPreferences } from '$lib/stores/comment-editor-preferences.svelte';
	import Editor from './Editor.svelte';

	let {
		content,
		allowStaffOnly = false,
		staffOnly = false,
		markdown = false
	}: {
		content: string;
		allowStaffOnly?: boolean;
		staffOnly?: boolean;
		markdown?: boolean;
	} = $props();

	const annotation = $state({
		id: 'storybook-comment',
		content: untrack(() => content),
		staffOnly: untrack(() => staffOnly)
	});
	createCommentEditorPreferences(untrack(() => markdown));
</script>

<div class="w-[42rem] max-w-[92vw] rounded-xl border border-surface-300-700 bg-surface-50-950">
	<Editor
		{annotation}
		registerEditor={() => undefined}
		deleteComment={() => undefined}
		{allowStaffOnly}
		onContentChange={(value) => (annotation.content = value)}
		onStaffOnlyChange={(value) => (annotation.staffOnly = value)}
		onCopyLink={() => undefined}
		onMove={() => undefined}
	/>
</div>
