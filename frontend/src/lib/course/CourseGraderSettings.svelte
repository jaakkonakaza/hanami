<script lang="ts">
	import ChevronDownIcon from '@lucide/svelte/icons/chevron-down';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import PlusIcon from '@lucide/svelte/icons/plus';
	import Trash2Icon from '@lucide/svelte/icons/trash-2';
	import EmptyState from '$lib/components/EmptyState.svelte';
	import FormField from '$lib/components/FormField.svelte';
	import { m } from '$lib/paraglide/messages';
	import { cn } from '$lib/utils/tailwind';
	import { courseSettingsSectionClass } from './course-settings-styles';
	import GraderAssignmentFields from './GraderAssignmentFields.svelte';
	import SettingsSectionHeading from './SettingsSectionHeading.svelte';
	import type {
		ConfiguredGraderView,
		CourseGrader,
		VersionedCourseConfiguration
	} from './course-configuration-models';

	let {
		draft,
		staff,
		adding,
		onAddByEmail,
		onRemove,
		onUpdate
	}: {
		draft: VersionedCourseConfiguration;
		staff: ConfiguredGraderView[];
		adding: boolean;
		onAddByEmail: (email: string) => Promise<boolean>;
		onRemove: (userId: number) => void;
		onUpdate: (userId: number, patch: Partial<CourseGrader>) => void;
	} = $props();

	let query = $state('');
	let email = $state('');
	let emailError = $state('');
	let emailInput = $state<HTMLInputElement | null>(null);
	let expandedGraderId = $state<number | null>(null);

	const languageOptions = $derived(
		draft.languages.map((language) => ({ value: language, label: language }))
	);
	const visibleTags = $derived(
		draft.tags.filter((tag) => draft.visibleTagSlugs.includes(tag.slug))
	);
	const filteredStaff = $derived.by(() => {
		const normalizedQuery = query.trim().toLowerCase();
		if (!normalizedQuery) return staff;
		return staff.filter((member) =>
			`${member.fullName ?? ''} ${member.username} ${member.userId}`
				.toLowerCase()
				.includes(normalizedQuery)
		);
	});

	function displayName(member: ConfiguredGraderView): string {
		return member.fullName || member.username || String(member.userId);
	}

	function roleLabel(role: ConfiguredGraderView['role']): string {
		return role === 'TEACHER' ? m.home_role_teacher() : m.home_role_assistant();
	}

	function summary(member: ConfiguredGraderView): string {
		const grader = draft.graders.find((entry) => entry.userId === member.userId);
		const claims = [
			...(grader?.languages ?? []),
			...(grader?.feedbackTags ?? []),
			...(grader?.gradingTags ?? [])
		];
		return claims.length > 0 ? claims.join(', ') : m.settings_graders_no_claims();
	}

	async function addGrader() {
		if (!emailInput?.checkValidity()) {
			emailError = m.settings_graders_email_invalid();
			return;
		}
		if (await onAddByEmail(email)) {
			email = '';
			emailError = '';
		}
	}

	function removeGrader(userId: number) {
		if (expandedGraderId === userId) expandedGraderId = null;
		onRemove(userId);
	}
</script>

<section class={courseSettingsSectionClass} aria-labelledby="settings-graders">
	<SettingsSectionHeading
		id="settings-graders"
		section="graders"
		title={m.settings_graders_title()}
		intro={m.settings_graders_intro()}
	/>

	<form
		class="flex flex-wrap items-end gap-2"
		novalidate
		onsubmit={(event) => {
			event.preventDefault();
			void addGrader();
		}}
	>
		<FormField
			id="settings-add-grader"
			label={m.settings_graders_add_label()}
			error={emailError}
			class="min-w-56 flex-1"
		>
			{#snippet children({ id, describedBy })}
				<input
					bind:this={emailInput}
					{id}
					class="input"
					type="email"
					required
					bind:value={email}
					oninput={() => (emailError = '')}
					placeholder={m.settings_graders_add_placeholder()}
					autocomplete="off"
					aria-describedby={describedBy}
					aria-invalid={emailError ? 'true' : undefined}
				/>
			{/snippet}
		</FormField>
		<button type="submit" class="btn preset-tonal" disabled={!email.trim() || adding}>
			{#if adding}
				<LoaderIcon class="size-4 animate-spin" />
			{:else}
				<PlusIcon class="size-4" />
			{/if}
			{m.settings_graders_add()}
		</button>
	</form>

	<FormField id="settings-filter-graders" label={m.settings_graders_filter()} labelHidden>
		{#snippet children({ id })}
			<input
				{id}
				class="input"
				bind:value={query}
				placeholder={m.settings_graders_filter()}
				disabled={staff.length === 0}
			/>
		{/snippet}
	</FormField>

	{#if staff.length === 0}
		<EmptyState body={m.settings_graders_empty()} />
	{:else if filteredStaff.length === 0}
		<EmptyState body={m.settings_graders_filter_empty()} />
	{:else}
		<ul class="-mx-5 divide-y divide-surface-300-700 border-y border-surface-300-700 md:-mx-6">
			{#each filteredStaff as member (member.userId)}
				{@const grader = draft.graders.find((entry) => entry.userId === member.userId)}
				{@const expanded = expandedGraderId === member.userId}
				<li class="px-5 py-3 md:px-6">
					<div class="flex items-start gap-3">
						<button
							type="button"
							class="flex min-w-0 flex-1 items-start gap-3 text-left"
							aria-expanded={expanded}
							onclick={() => (expandedGraderId = expanded ? null : member.userId)}
						>
							<ChevronDownIcon
								class={cn(
									'size-4 shrink-0 text-surface-500 transition-transform',
									expanded && 'rotate-180'
								)}
								aria-hidden="true"
							/>
							<span class="min-w-0 flex-1">
								<span class="flex min-w-0 flex-wrap items-center gap-2">
									<span class="truncate font-medium dark:text-surface-100"
										>{displayName(member)}</span
									>
									<span
										class="rounded-full bg-surface-200-800 px-2 py-0.5 text-xs text-surface-700-300"
									>
										{roleLabel(member.role)}
									</span>
								</span>
								<span class="block truncate text-xs text-surface-600-400">{summary(member)}</span>
							</span>
						</button>
						<button
							type="button"
							class="touch-target btn-icon preset-tonal btn-icon-sm"
							aria-label={m.settings_graders_remove({ name: displayName(member) })}
							title={m.settings_graders_remove({ name: displayName(member) })}
							onclick={() => removeGrader(member.userId)}
						>
							<Trash2Icon class="size-4" />
						</button>
					</div>

					{#if expanded}
						<GraderAssignmentFields
							idPrefix="grader"
							grader={grader ?? {
								userId: member.userId,
								languages: [],
								feedbackTags: [],
								gradingTags: []
							}}
							graderName={displayName(member)}
							{languageOptions}
							{visibleTags}
							languagePlaceholder={m.settings_staff_add_language()}
							tagPlaceholder={m.settings_staff_add_tag()}
							class="mt-3 grid gap-3 border-t border-surface-300-700 pt-3 md:grid-cols-3"
							onChange={(patch) => onUpdate(member.userId, patch)}
						/>
					{/if}
				</li>
			{/each}
		</ul>
	{/if}
</section>
