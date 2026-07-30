<script lang="ts">
	import GradingSubmissionsPage from '$lib/grading/submissions/GradingSubmissionsPage.svelte';
	import GradingQueueSkeleton from '$lib/grading/submissions/GradingQueueSkeleton.svelte';
	import RegionLoadError from '$lib/components/RegionLoadError.svelte';
	import { gradingQueueLoadKey } from '$lib/navigation/load-keys';
	import StreamedRegionView from '$lib/navigation/StreamedRegionView.svelte';
	import { m } from '$lib/paraglide/messages';
	import { pageTitle } from '$lib/utils/page-title';

	let { data } = $props();
</script>

<svelte:head><title>{pageTitle(m.submissions_title(), data.course?.name)}</title></svelte:head>

{#if data.course && data.submissionsRegion}
	{@const course = data.course}
	<StreamedRegionView source={data.submissionsRegion}>
		{#snippet pending()}<GradingQueueSkeleton />{/snippet}
		{#snippet children(submissions)}
			{#key submissions.exerciseId}
				<GradingSubmissionsPage data={{ ...data, ...submissions }} />
			{/key}
		{/snippet}
		{#snippet error(requestId)}<RegionLoadError
				dependency={gradingQueueLoadKey(course.id)}
				{requestId}
			/>{/snippet}
	</StreamedRegionView>
{:else}
	<GradingSubmissionsPage {data} />
{/if}
