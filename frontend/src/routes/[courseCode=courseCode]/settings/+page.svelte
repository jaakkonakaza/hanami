<script lang="ts">
	import CourseSettingsPage from '$lib/course/CourseSettingsPage.svelte';
	import { pageTitle } from '$lib/utils/page-title';
	import { m } from '$lib/paraglide/messages';
	import CourseSettingsSkeleton from '$lib/course/CourseSettingsSkeleton.svelte';
	import RegionLoadError from '$lib/components/RegionLoadError.svelte';
	import { courseSettingsLoadKey } from '$lib/navigation/load-keys';
	import StreamedRegionView from '$lib/navigation/StreamedRegionView.svelte';

	let { data } = $props();
</script>

<svelte:head>
	<title>{pageTitle(m.nav_settings(), data.course?.name)}</title>
</svelte:head>

{#if data.course}
	<StreamedRegionView source={data.settingsRegion}>
		{#snippet pending()}<CourseSettingsSkeleton />{/snippet}
		{#snippet children(settingsPage)}<CourseSettingsPage
				course={data.course}
				initialSettings={settingsPage.settings}
				initialStaff={settingsPage.staff}
				draftContext={settingsPage.draftContext}
				highlightLanguageOptions={settingsPage.highlightLanguageOptions}
				docsUrl={data.docsUrl}
			/>{/snippet}
		{#snippet error(requestId)}<RegionLoadError
				dependency={courseSettingsLoadKey(data.course.id)}
				{requestId}
			/>{/snippet}
	</StreamedRegionView>
{:else}
	<CourseSettingsPage
		course={data.course}
		initialSettings={data.settings}
		initialStaff={data.staff}
		draftContext={data.draftContext}
		highlightLanguageOptions={data.highlightLanguageOptions}
		docsUrl={data.docsUrl}
	/>
{/if}
