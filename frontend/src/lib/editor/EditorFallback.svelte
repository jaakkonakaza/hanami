<script lang="ts">
	import SanitizedHtml from '$lib/html/SanitizedHtml.svelte';
	import type { SanitizedHtml as SafeHtml } from '$lib/html/sanitized-html';
	import { isEmptyHtml } from '$lib/documents/schema';
	import { m } from '$lib/paraglide/messages';
	import { cn } from '$lib/utils/tailwind';

	let {
		content,
		contentClass
	}: {
		content: SafeHtml;
		contentClass: string;
	} = $props();
</script>

<div
	role="textbox"
	aria-readonly="true"
	aria-label={m.editor_comment_placeholder()}
	class={cn('editor-fallback tiptap ProseMirror', contentClass)}
>
	{#if isEmptyHtml(content)}
		<p class="is-editor-empty" data-placeholder={m.editor_comment_placeholder()}></p>
	{:else}
		<SanitizedHtml html={content} />
	{/if}
</div>
