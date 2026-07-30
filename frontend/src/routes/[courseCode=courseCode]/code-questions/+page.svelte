<script lang="ts">
	import CodeQuestionListPage from '$lib/code-questions/CodeQuestionListPage.svelte';
	import CodeQuestionListSkeleton from '$lib/code-questions/CodeQuestionListSkeleton.svelte';
	import RegionLoadError from '$lib/components/RegionLoadError.svelte';
	import { codeQuestionListLoadKey } from '$lib/navigation/load-keys';
	import StreamedRegionView from '$lib/navigation/StreamedRegionView.svelte';
	import { m } from '$lib/paraglide/messages';
	import { pageTitle } from '$lib/utils/page-title';

	let { data } = $props();
</script>

<svelte:head>
	<title>{pageTitle(m.code_questions_title(), data.course.name)}</title>
</svelte:head>

{#key data.course.id}
	<StreamedRegionView source={data.listRegion}>
		{#snippet pending()}
			<CodeQuestionListSkeleton staff={data.course.role !== 'STUDENT'} />
		{/snippet}
		{#snippet children(list)}
			<CodeQuestionListPage course={data.course} {list} aplusUrl={data.aplusUrl} />
		{/snippet}
		{#snippet error(requestId)}
			<RegionLoadError dependency={codeQuestionListLoadKey(data.course.id)} {requestId} />
		{/snippet}
	</StreamedRegionView>
{/key}
