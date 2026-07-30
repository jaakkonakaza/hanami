<script lang="ts">
	import { untrack, type ComponentProps } from 'svelte';
	import { createCommentEditorPreferences } from '$lib/stores/comment-editor-preferences.svelte';
	import CodeBlock from './CodeBlock.svelte';

	let {
		markdownMode = false,
		...props
	}: ComponentProps<typeof CodeBlock> & { markdownMode?: boolean } = $props();

	createCommentEditorPreferences(untrack(() => markdownMode));
</script>

<CodeBlock {...props} />
