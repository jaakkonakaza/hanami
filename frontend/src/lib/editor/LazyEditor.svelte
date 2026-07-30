<script lang="ts">
	import { onMount } from 'svelte';
	import { sanitizeEditorHtml } from '$lib/html/sanitized-html';
	import type { CommentEditorProps } from './editor-contract';
	import EditorFallback from './EditorFallback.svelte';
	import { commentEditorContentClass } from './editor-content';

	let props: CommentEditorProps = $props();
	let editorModule = $state<Promise<typeof import('./Editor.svelte')> | null>(null);

	onMount(() => {
		editorModule = import('./Editor.svelte');
	});
</script>

{#snippet fallback()}
	<EditorFallback
		content={sanitizeEditorHtml(props.annotation.content)}
		contentClass={commentEditorContentClass(props.contentClass)}
	/>
{/snippet}

{#if editorModule}
	<svelte:boundary>
		{#await editorModule}
			{@render fallback()}
		{:then module}
			<module.default {...props} />
		{/await}
		{#snippet failed()}
			{@render fallback()}
		{/snippet}
	</svelte:boundary>
{:else}
	{@render fallback()}
{/if}
