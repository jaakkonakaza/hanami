<script lang="ts">
	import GradingOverviewPage from '$lib/grading/GradingOverviewPage.svelte';
	import GradingOverviewSkeleton from '$lib/grading/GradingOverviewSkeleton.svelte';
	import RegionLoadError from '$lib/components/RegionLoadError.svelte';
	import { gradingOverviewLoadKey } from '$lib/navigation/load-keys';
	import StreamedRegionView from '$lib/navigation/StreamedRegionView.svelte';
	import { m } from '$lib/paraglide/messages';
	import { pageTitle } from '$lib/utils/page-title';

	let { data } = $props();
</script>

<svelte:head><title>{pageTitle(m.grading_index_title(), data.course?.name)}</title></svelte:head>

{#if data.course}
	<StreamedRegionView source={data.overviewRegion}>
		{#snippet pending()}<GradingOverviewSkeleton
				teacher={data.course.role === 'TEACHER'}
			/>{/snippet}
		{#snippet children(overview)}<GradingOverviewPage data={{ ...data, ...overview }} />{/snippet}
		{#snippet error(requestId)}<RegionLoadError
				dependency={gradingOverviewLoadKey(data.course.id)}
				{requestId}
			/>{/snippet}
	</StreamedRegionView>
{:else}
	<GradingOverviewPage {data} />
{/if}
