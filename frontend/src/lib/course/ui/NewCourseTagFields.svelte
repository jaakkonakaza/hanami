<script lang="ts">
	import EmptyState from '$lib/components/EmptyState.svelte';
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import { m } from '$lib/paraglide/messages';
	import SettingsSectionHeading from '../SettingsSectionHeading.svelte';
	import TagVisibilityToggleList from '../TagVisibilityToggleList.svelte';
	import type { NewCourseDraftState } from '../model/new-course-draft-state.svelte';

	let { state }: { state: NewCourseDraftState } = $props();
</script>

<section class="space-y-3" aria-labelledby="new-course-tags">
	<SettingsSectionHeading
		id="new-course-tags"
		section="tags"
		title={m.settings_tags_title()}
		intro={m.settings_tags_intro()}
		compact
	/>
	{#if state.loadingTarget}
		<div class="flex flex-wrap gap-2" aria-hidden="true">
			<SkeletonBar class="h-7 w-20 animate-pulse rounded-full" />
			<SkeletonBar class="h-7 w-24 animate-pulse rounded-full" />
			<SkeletonBar class="h-7 w-16 animate-pulse rounded-full" />
		</div>
	{:else if state.availableTags.length === 0}
		<EmptyState body={m.settings_tags_empty()} />
	{:else}
		<TagVisibilityToggleList
			tags={state.availableTags}
			value={state.visibleTagSlugs}
			onValueChange={(tags) => state.setVisibleTags(tags)}
			disabled={state.formDisabled}
			enableLabel={(tagName) => m.settings_tag_enable({ name: tagName })}
			disableLabel={(tagName) => m.settings_tag_disable({ name: tagName })}
		/>
	{/if}
</section>
