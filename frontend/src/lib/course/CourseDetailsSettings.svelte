<script lang="ts">
	import FormField from '$lib/components/FormField.svelte';
	import SettingsToggleRow from '$lib/components/SettingsToggleRow.svelte';
	import { courseSettingsSectionClass } from './course-settings-styles';
	import CourseLanguageFields from './LanguageFields.svelte';
	import SettingsSectionHeading from './SettingsSectionHeading.svelte';
	import type { VersionedCourseConfiguration } from './course-configuration-models';
	import { m } from '$lib/paraglide/messages';

	let {
		draft,
		nameError,
		onUpdate,
		onLanguagesChange
	}: {
		draft: VersionedCourseConfiguration;
		nameError: string;
		onUpdate: (patch: Partial<VersionedCourseConfiguration>) => void;
		onLanguagesChange: (languages: string[]) => void;
	} = $props();
</script>

<section class={courseSettingsSectionClass} aria-labelledby="settings-general">
	<SettingsSectionHeading
		id="settings-general"
		section="general"
		title={m.settings_general_title()}
		intro={m.settings_general_intro()}
	/>

	<FormField id="settings-name" label={m.settings_name_label()} error={nameError}>
		{#snippet children({ id, describedBy })}
			<input
				{id}
				class="input"
				value={draft.name}
				oninput={(event) => onUpdate({ name: event.currentTarget.value })}
				autocomplete="off"
				aria-describedby={describedBy}
				aria-invalid={nameError ? 'true' : undefined}
			/>
		{/snippet}
	</FormField>

	<CourseLanguageFields
		idPrefix="settings"
		languages={draft.languages}
		onValueChange={onLanguagesChange}
	/>

	<div class="overflow-hidden rounded-2xl bg-surface-100-900">
		<SettingsToggleRow
			id="settings-listed"
			label={m.settings_listed_label()}
			hint={m.settings_listed_hint()}
			checked={draft.listed}
			onCheckedChange={(checked) => onUpdate({ listed: checked })}
		/>
	</div>
</section>
