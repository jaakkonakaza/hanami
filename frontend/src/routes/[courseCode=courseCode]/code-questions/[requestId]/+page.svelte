<script lang="ts">
	import CodeQuestionWorkspace from '$lib/code-questions/CodeQuestionWorkspace.svelte';
	import { pageTitle } from '$lib/utils/page-title';

	let { data } = $props();
</script>

<svelte:head>
	<title>{pageTitle(data.detail.summary.title, data.course.name)}</title>
</svelte:head>

{#key data.detail.summary.id}
	<CodeQuestionWorkspace
		course={data.course}
		detail={data.detail}
		initialFile={data.initialFile}
		aplusUrl={data.aplusUrl}
		initialFilePanePercent={data.filePanePercent}
		initialCommentRailWidth={data.commentRailWidth}
	/>
{/key}
