<script lang="ts">
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import PlusIcon from '@lucide/svelte/icons/plus';
	import Trash2Icon from '@lucide/svelte/icons/trash-2';
	import EmptyState from '$lib/components/EmptyState.svelte';
	import FormField from '$lib/components/FormField.svelte';
	import { m } from '$lib/paraglide/messages';
	import GraderAssignmentFields from '../GraderAssignmentFields.svelte';
	import SettingsSectionHeading from '../SettingsSectionHeading.svelte';
	import type { NewCourseDraftState } from '../model/new-course-draft-state.svelte';

	let { state }: { state: NewCourseDraftState } = $props();
	const graderLabel = (userId: number) => {
		const profile = state.graderProfiles[userId];
		return profile?.fullName || profile?.username || String(userId);
	};
</script>

<section class="space-y-3" aria-labelledby="new-course-graders">
	<SettingsSectionHeading
		id="new-course-graders"
		section="graders"
		title={m.settings_graders_title()}
		intro={m.settings_graders_intro()}
		compact
	/>
	<form
		class="flex flex-wrap items-end gap-2"
		onsubmit={(event) => {
			event.preventDefault();
			void state.addGrader();
		}}
	>
		<FormField
			id="new-course-add-grader"
			label={m.settings_graders_add_label()}
			class="min-w-56 flex-1"
		>
			{#snippet children({ id })}
				<input
					{id}
					class="input"
					type="email"
					bind:value={state.addEmail}
					placeholder={m.settings_graders_add_placeholder()}
					disabled={state.formDisabled || state.addingGrader}
				/>
			{/snippet}
		</FormField>
		<button
			type="submit"
			class="btn preset-tonal"
			disabled={!state.addEmail.trim() || state.formDisabled || state.addingGrader}
		>
			{#if state.addingGrader}<LoaderIcon class="size-4 animate-spin" />{:else}<PlusIcon
					class="size-4"
				/>{/if}
			{m.settings_graders_add()}
		</button>
	</form>
	{#if state.graders.length === 0}
		<EmptyState body={m.settings_graders_empty()} />
	{:else}
		<ul class="space-y-3">
			{#each state.graders as grader (grader.userId)}
				{@const name = graderLabel(grader.userId)}
				<li class="space-y-2 rounded-xl border border-surface-300-700 p-3">
					<div class="flex items-center justify-between gap-2">
						<span class="text-sm font-medium">{name}</span>
						<button
							type="button"
							class="touch-target btn-icon preset-tonal btn-icon-sm"
							aria-label={m.settings_graders_remove({ name })}
							title={m.settings_graders_remove({ name })}
							disabled={state.formDisabled}
							onclick={() => state.removeGrader(grader.userId)}
							><Trash2Icon class="size-4" /></button
						>
					</div>
					<GraderAssignmentFields
						idPrefix="new-course-grader"
						{grader}
						graderName={name}
						languageOptions={state.graderLanguageOptions}
						visibleTags={state.visibleTags}
						languagePlaceholder={m.settings_grader_languages_input({ name })}
						tagPlaceholder={m.settings_grader_tags_input({ name })}
						disabled={state.formDisabled}
						class="space-y-2"
						onChange={(patch) => state.updateGrader(grader.userId, patch)}
					/>
				</li>
			{/each}
		</ul>
	{/if}
</section>
