<script lang="ts">
	import LazyEditor from '$lib/editor/LazyEditor.svelte';
	import SanitizedHtml from '$lib/html/SanitizedHtml.svelte';
	import { sanitizeEditorHtml } from '$lib/html/sanitized-html';

	let {
		id,
		label,
		value = $bindable(),
		disabled = false
	}: { id: string; label: string; value: string; disabled?: boolean } = $props();

	const field = $derived({ id, content: value });
</script>

<section class="space-y-1">
	<h3 class="text-sm font-medium text-surface-700-300">{label}</h3>
	{#if disabled}
		<div class="prose prose-sm max-w-none px-2 py-1 dark:prose-invert">
			<SanitizedHtml html={sanitizeEditorHtml(value)} />
		</div>
	{:else}
		<div class="overflow-hidden rounded-lg border border-surface-300-700 dark:bg-surface-950">
			<LazyEditor
				annotation={field}
				registerEditor={() => {}}
				deleteComment={() => (value = '')}
				onContentChange={(content) => (value = content)}
			/>
		</div>
	{/if}
</section>
