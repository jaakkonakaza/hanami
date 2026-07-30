<script lang="ts">
	import DefaultLanguageControl from '$lib/course/DefaultLanguageControl.svelte';
	import MultiSelectCombobox from '$lib/components/MultiSelectCombobox.svelte';
	import {
		isLanguageSlug,
		prioritizeCourseLanguage
	} from '$lib/course/course-configuration-validation';
	import { m } from '$lib/paraglide/messages';

	const COMMON_LANGUAGES = ['en', 'fi', 'sv', 'de', 'fr', 'es', 'ru', 'zh', 'ja'];

	let {
		idPrefix,
		languages,
		disabled = false,
		onValueChange
	}: {
		idPrefix: string;
		languages: string[];
		disabled?: boolean;
		onValueChange: (languages: string[]) => void;
	} = $props();

	const options = $derived(
		[...new Set([...COMMON_LANGUAGES, ...languages])].map((language) => ({
			value: language,
			label: language
		}))
	);
	const defaultLanguageOptions = $derived(
		languages.toSorted((left, right) => left.localeCompare(right))
	);
</script>

<MultiSelectCombobox
	id={`${idPrefix}-languages`}
	label={m.settings_languages_label()}
	placeholder={m.settings_languages_add()}
	{options}
	value={languages}
	{disabled}
	{onValueChange}
	allowCustomValue
	minimumSelected={1}
	sanitizeValue={(value) => value.trim().toLowerCase()}
	validateCustomValue={isLanguageSlug}
	customValueLabel={(language) => m.settings_languages_add_custom({ language })}
	noResultsLabel={m.settings_languages_invalid()}
	removeLabel={(option) => m.settings_remove_value({ value: option.label })}
/>

<DefaultLanguageControl
	id={`${idPrefix}-default-language`}
	label={m.settings_default_language_label()}
	hint={m.settings_default_language_hint()}
	languages={defaultLanguageOptions}
	value={languages[0]}
	{disabled}
	onValueChange={(language) => onValueChange(prioritizeCourseLanguage(languages, language))}
/>
