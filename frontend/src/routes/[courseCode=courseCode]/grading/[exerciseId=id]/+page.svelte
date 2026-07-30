<script lang="ts">
	import { resolve } from '$app/paths';
	import AppErrorPage from '$lib/components/AppErrorPage.svelte';
	import GradingWorkspacePage from '$lib/grading/workspace-ui/GradingWorkspacePage.svelte';
	import GradingWorkspaceShellSkeleton from '$lib/grading/workspace-ui/GradingWorkspaceShellSkeleton.svelte';
	import StreamedRegionView from '$lib/navigation/StreamedRegionView.svelte';
	import { m } from '$lib/paraglide/messages';
	import { pageTitle } from '$lib/utils/page-title';

	let { data } = $props();
</script>

<svelte:head><title>{pageTitle(data.rubricTitle, m.grading_index_title())}</title></svelte:head>

<StreamedRegionView source={data.workspaceRegion}>
	{#snippet pending()}<GradingWorkspaceShellSkeleton layout={data.layout} />{/snippet}
	{#snippet children(workspace)}<GradingWorkspacePage data={workspace} />{/snippet}
	{#snippet error(requestId)}<AppErrorPage
			status={500}
			heading={m.error_grading_title()}
			fallbackMessage={m.error_grading_body()}
			backHref={resolve(`/${data.course?.slug ?? ''}/grading`)}
			backLabel={m.error_grading_back()}
			{requestId}
		/>{/snippet}
</StreamedRegionView>
