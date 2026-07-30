<script lang="ts">
	import GraderAssignmentQueue from './GraderAssignmentQueue.svelte';
	import TeacherGradingOverview from './TeacherGradingOverview.svelte';
	import { exerciseOverview, graderWorkloads } from './overview';
	import type { GradingOverviewPageData } from './overview-page';
	import { m } from '$lib/paraglide/messages';
	import { pageTitle } from '$lib/utils/page-title';
	import { loadAssignmentOverviewPage } from './grading-overview.remote';

	let { data }: { data: GradingOverviewPageData } = $props();
	const slug = $derived(data.course?.slug ?? '');
	const courseId = $derived(data.course?.id ?? 0);
	const title = $derived(pageTitle(m.grading_index_title(), data.course?.name));
	const exerciseRows = $derived(exerciseOverview(data.catalog, data.overview.exercises));
	const viewer = $derived(
		data.me ? { userId: data.me.userId, name: data.me.fullName || data.me.username } : null
	);
	const workloads = $derived(
		graderWorkloads(data.staff, data.overview.workloads, data.catalog, viewer)
	);
</script>

<svelte:head><title>{title}</title></svelte:head>

{#if data.course?.role === 'TEACHER'}
	<TeacherGradingOverview {slug} rows={exerciseRows} {workloads} summary={data.overview.summary} />
{:else if data.course}
	<GraderAssignmentQueue
		{courseId}
		{slug}
		initial={data.assigned}
		loadPage={(input) => loadAssignmentOverviewPage(input)}
		preferences={data.preferences}
	/>
{/if}
