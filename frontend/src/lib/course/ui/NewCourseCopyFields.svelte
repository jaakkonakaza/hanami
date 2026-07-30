<script lang="ts">
	import InfoIcon from '@lucide/svelte/icons/info';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import FormField from '$lib/components/FormField.svelte';
	import { m } from '$lib/paraglide/messages';
	import type {
		ConfiguredCourseSource,
		NewCourseDraftState
	} from '../model/new-course-draft-state.svelte';

	let { state, sources }: { state: NewCourseDraftState; sources: ConfiguredCourseSource[] } =
		$props();
</script>

{#if sources.length > 0}
	<FormField id="new-course-copy" label={m.settings_new_course_copy()}>
		{#snippet children({ id })}
			<select
				{id}
				class="input bg-surface-50-950 px-3 py-2 text-sm"
				bind:value={state.copyFromCourseId}
				disabled={state.formDisabled}
				onchange={() => void state.loadCopy(state.copyFromCourseId)}
			>
				<option value={null}>{m.settings_new_course_copy_none()}</option>
				{#each sources as source (source.id)}
					<option value={source.id}>{source.name}</option>
				{/each}
			</select>
		{/snippet}
	</FormField>
{/if}

{#if state.loadingTarget}
	<span class="sr-only" role="status">{m.settings_new_course_target_loading()}</span>
{:else if state.loadingCopy}
	<p class="inline-flex items-center gap-2 text-sm text-surface-700-300" role="status">
		<LoaderIcon class="size-4 animate-spin" aria-hidden="true" />
		{m.settings_new_course_copy_loading()}
	</p>
{:else if state.copySummary}
	<div
		class="flex gap-2 rounded-xl border border-primary-300 bg-primary-50 p-3 text-sm text-primary-900 dark:border-primary-800 dark:bg-primary-950/40 dark:text-primary-200"
		role="status"
	>
		<InfoIcon class="mt-0.5 size-4 shrink-0" aria-hidden="true" />
		<p>
			{state.copySummary.skippedTagCount > 0 || state.copySummary.skippedGraderCount > 0
				? m.settings_new_course_copy_partial({
						name: state.copySummary.sourceName,
						tagCount: state.copySummary.skippedTagCount,
						graderCount: state.copySummary.skippedGraderCount
					})
				: m.settings_new_course_copy_complete({ name: state.copySummary.sourceName })}
		</p>
	</div>
{/if}
