<script lang="ts">
	import { highlightCodeHtml } from '$lib/utils/lowlight';
	import { escapeHtml } from '$lib/utils/html';
	import SanitizedHtml from '$lib/html/SanitizedHtml.svelte';
	import { trustedHighlightedHtml } from '$lib/html/sanitized-html';

	let {
		value,
		oninput,
		label,
		placeholder
	}: {
		value: string;
		oninput: (value: string) => void;
		label: string;
		placeholder: string;
	} = $props();

	function highlightMarkdown(markdown: string): string {
		const lines = markdown.split('\n');
		const output: string[] = [];
		let fence: { marker: string; language: string; lines: string[] } | null = null;

		for (const line of lines) {
			if (fence) {
				if (line.trimStart().startsWith(fence.marker)) {
					output.push(highlightCodeHtml(fence.lines.join('\n'), fence.language));
					output.push(escapeHtml(line));
					fence = null;
				} else {
					fence.lines.push(line);
				}
				continue;
			}

			const opening = line.match(/^\s*(`{3,}|~{3,})\s*([\w+-]*)/);
			if (opening) {
				output.push(escapeHtml(line));
				fence = { marker: opening[1], language: opening[2], lines: [] };
			} else {
				output.push(escapeHtml(line));
			}
		}

		if (fence) output.push(highlightCodeHtml(fence.lines.join('\n'), fence.language));
		return output.join('\n');
	}

	let textarea: HTMLTextAreaElement | null = $state(null);
	const highlighted = $derived(trustedHighlightedHtml(highlightMarkdown(value)));

	function resize() {
		if (!textarea) return;
		textarea.style.height = 'auto';
		textarea.style.height = `${textarea.scrollHeight}px`;
	}

	$effect(() => {
		void value;
		queueMicrotask(resize);
	});
</script>

<div class="relative grid">
	<pre
		aria-hidden="true"
		class="pointer-events-none col-start-1 row-start-1 m-0 min-h-0 overflow-hidden bg-transparent p-3 pr-10 font-mono text-sm leading-relaxed whitespace-pre-wrap text-surface-900-100"><code
			><SanitizedHtml html={highlighted} /></code
		></pre>
	<!-- eslint-enable svelte/no-at-html-tags -->
	<textarea
		aria-label={label}
		{value}
		oninput={(event) => {
			oninput(event.currentTarget.value);
			resize();
		}}
		bind:this={textarea}
		rows="1"
		spellcheck="false"
		class="col-start-1 row-start-1 min-h-0 w-full resize-none overflow-hidden bg-transparent p-3 pr-10 font-mono text-sm leading-relaxed whitespace-pre-wrap text-transparent caret-surface-900 outline-none placeholder:text-surface-400 dark:caret-surface-100"
		{placeholder}></textarea>
</div>
