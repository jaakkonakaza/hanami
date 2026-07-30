<script lang="ts">
	import type { Editor } from '@tiptap/core';
	import { m } from '$lib/paraglide/messages';
	import { cn } from '$lib/utils/tailwind';
	import type { SanitizedHtml as SafeHtml } from '$lib/html/sanitized-html';
	import EditorFallback from './EditorFallback.svelte';
	import MarkdownSourceEditor from './MarkdownSourceEditor.svelte';

	type Props = {
		id: string;
		element: HTMLElement | null;
		editor: Editor | null;
		markdownMode: boolean;
		markdown: string;
		initialContent: SafeHtml;
		contentClass: string;
		mounted: boolean;
		onMarkdownChange: (value: string) => void;
		onContextMenu?: (event: MouseEvent) => void;
	};

	let {
		id,
		element = $bindable(),
		editor,
		markdownMode,
		markdown,
		initialContent,
		contentClass,
		mounted,
		onMarkdownChange,
		onContextMenu
	}: Props = $props();
</script>

{#if markdownMode}
	<MarkdownSourceEditor
		value={markdown}
		oninput={onMarkdownChange}
		label={m.editor_markdown_mode()}
		placeholder={m.editor_comment_placeholder()}
	/>
{/if}
<div
	{id}
	role="presentation"
	onkeydown={(event) => {
		if (event.key === 'Tab' && !event.shiftKey && editor?.isActive('codeBlock')) {
			event.preventDefault();
			editor.commands.insertContent('  ');
		}
	}}
	oncontextmenu={onContextMenu}
	class={cn(
		'editor prose prose-sm w-full max-w-none cursor-text placeholder:text-surface-400 focus:outline-none dark:prose-invert',
		markdownMode && 'hidden'
	)}
	bind:this={element}
>
	{#if !mounted}
		<EditorFallback content={initialContent} {contentClass} />
	{/if}
</div>

<style>
	.editor:empty::before {
		content: ' ';
		pointer-events: none;
		margin: calc(var(--spacing) * 2);
		font-size: 1rem;
	}
</style>
