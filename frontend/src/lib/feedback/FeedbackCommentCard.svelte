<script lang="ts">
	import CommentBlockLabel from '$lib/annotations/CommentBlockLabel.svelte';
	import SanitizedHtml from '$lib/html/SanitizedHtml.svelte';
	import { sanitizeEditorHtml } from '$lib/html/sanitized-html';

	let { id, content }: { id: string; content: string } = $props();
</script>

<section id={`c-${id}`} class="rounded-lg">
	<div class="mb-1 px-1">
		<CommentBlockLabel />
	</div>
	<div
		class="rounded border border-surface-300-700 bg-surface-50-950 p-3 shadow-md shadow-black/10"
	>
		<div class="tiptap prose prose-sm max-w-none dark:prose-invert">
			<SanitizedHtml html={sanitizeEditorHtml(content)} />
		</div>
	</div>
</section>
