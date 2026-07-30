<script lang="ts">
	import AplusUserTagCombobox from '$lib/aplus/UserTagCombobox.svelte';
	import type { AplusUserTag } from '$lib/aplus/user-tags';
	import MultiSelectCombobox, {
		type MultiSelectOption
	} from '$lib/components/MultiSelectCombobox.svelte';
	import type { CourseGrader } from './course-configuration-models';
	import { m } from '$lib/paraglide/messages';

	let {
		idPrefix,
		grader,
		graderName,
		languageOptions,
		visibleTags,
		languagePlaceholder,
		tagPlaceholder,
		disabled = false,
		class: className,
		onChange
	}: {
		idPrefix: string;
		grader: CourseGrader;
		graderName: string;
		languageOptions: MultiSelectOption[];
		visibleTags: AplusUserTag[];
		languagePlaceholder: string;
		tagPlaceholder: string;
		disabled?: boolean;
		class?: string;
		onChange: (patch: Partial<CourseGrader>) => void;
	} = $props();

	const removeLabel = (value: string) =>
		m.settings_remove_grader_value({ value, name: graderName });
</script>

<div class={className}>
	<MultiSelectCombobox
		id={`${idPrefix}-languages-${grader.userId}`}
		label={m.settings_staff_languages_label()}
		placeholder={languagePlaceholder}
		options={languageOptions}
		value={grader.languages}
		{disabled}
		onValueChange={(languages) => onChange({ languages })}
		noResultsLabel={m.settings_combobox_no_matches()}
		removeLabel={(option) => removeLabel(option.label)}
	/>
	<AplusUserTagCombobox
		id={`${idPrefix}-feedback-tags-${grader.userId}`}
		label={m.settings_feedback_tags_label()}
		placeholder={tagPlaceholder}
		tags={visibleTags}
		value={grader.feedbackTags}
		{disabled}
		onValueChange={(feedbackTags) => onChange({ feedbackTags })}
		noResultsLabel={m.settings_combobox_no_matches()}
		{removeLabel}
	/>
	<AplusUserTagCombobox
		id={`${idPrefix}-grading-tags-${grader.userId}`}
		label={m.settings_grading_tags_label()}
		placeholder={tagPlaceholder}
		tags={visibleTags}
		value={grader.gradingTags}
		{disabled}
		onValueChange={(gradingTags) => onChange({ gradingTags })}
		noResultsLabel={m.settings_combobox_no_matches()}
		{removeLabel}
	/>
</div>
