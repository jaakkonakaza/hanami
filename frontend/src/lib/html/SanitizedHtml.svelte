<script lang="ts">
	import { getContext } from 'svelte';
	import {
		COURSE_HIGHLIGHT_LANGUAGES_CONTEXT,
		type CourseHighlightLanguages
	} from '$lib/course/highlight-languages-context';
	import { renderSanitizedHtml } from './render-sanitized-html';
	import type { SanitizedHtml } from './sanitized-html';

	let { html }: { html: SanitizedHtml } = $props();
	const courseHighlightLanguages =
		getContext<CourseHighlightLanguages | undefined>(COURSE_HIGHLIGHT_LANGUAGES_CONTEXT) ??
		(() => []);
	const renderedHtml = $derived(renderSanitizedHtml(html, courseHighlightLanguages()));
</script>

<div class="contents">
	<!-- eslint-disable-next-line svelte/no-at-html-tags -->
	{@html renderedHtml}
</div>
