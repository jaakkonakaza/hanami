<script lang="ts">
	import EyeIcon from '@lucide/svelte/icons/eye';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import RefreshCwIcon from '@lucide/svelte/icons/refresh-cw';
	import ActionHint from '$lib/components/ActionHint.svelte';
	import EmptyState from '$lib/components/EmptyState.svelte';
	import { m } from '$lib/paraglide/messages';
	import { courseSettingsSectionClass } from './course-settings-styles';
	import SettingsSectionHeading from './SettingsSectionHeading.svelte';
	import { courseRefreshPhaseLabel } from './course-refresh-job';
	import TagVisibilityToggleList from './TagVisibilityToggleList.svelte';
	import type { VersionedCourseConfiguration } from './course-configuration-models';

	let {
		draft,
		dirty,
		refreshing,
		refreshPhase,
		onVisibleTagsChange,
		onRefresh
	}: {
		draft: VersionedCourseConfiguration;
		dirty: boolean;
		refreshing: boolean;
		refreshPhase: string | null;
		onVisibleTagsChange: (tags: string[]) => boolean;
		onRefresh: () => void;
	} = $props();

	const enabledTagCount = $derived(
		draft.tags.filter((tag) => draft.visibleTagSlugs.includes(tag.slug)).length
	);
</script>

<section class={courseSettingsSectionClass} aria-labelledby="settings-tags">
	<div class="flex flex-wrap items-start justify-between gap-3">
		<SettingsSectionHeading
			id="settings-tags"
			section="tags"
			title={m.settings_tags_title()}
			intro={m.settings_tags_intro()}
		>
			{#snippet titleTrailing()}
				<span
					class="inline-flex items-center gap-1.5 rounded-full bg-surface-100-900 px-2 py-0.5 text-xs font-normal text-surface-700-300"
					role="status"
				>
					<EyeIcon class="size-3.5" aria-hidden="true" />
					{m.settings_tags_enabled_count({ enabled: enabledTagCount, total: draft.tags.length })}
				</span>
			{/snippet}
		</SettingsSectionHeading>
		<div class="flex flex-col items-start gap-1 sm:items-end">
			<button
				type="button"
				class="btn preset-tonal btn-sm"
				disabled={dirty || refreshing}
				aria-describedby={dirty ? 'settings-tag-refresh-hint' : undefined}
				onclick={onRefresh}
			>
				{#if refreshing}
					<LoaderIcon class="size-4 animate-spin" />
				{:else}
					<RefreshCwIcon class="size-4" />
				{/if}
				{m.settings_tags_refresh()}
			</button>
			<ActionHint
				id="settings-tag-refresh-hint"
				message={m.settings_save_before_refresh()}
				visible={dirty}
			/>
			{#if refreshPhase}<span class="text-xs text-surface-500" role="status"
					>{courseRefreshPhaseLabel(refreshPhase)}</span
				>{/if}
		</div>
	</div>

	{#if draft.tags.length === 0}
		<EmptyState body={m.settings_tags_empty()} />
	{:else}
		<TagVisibilityToggleList
			tags={draft.tags}
			value={draft.visibleTagSlugs}
			onValueChange={onVisibleTagsChange}
			enableLabel={(name) => m.settings_tag_enable({ name })}
			disableLabel={(name) => m.settings_tag_disable({ name })}
		/>
	{/if}
</section>
