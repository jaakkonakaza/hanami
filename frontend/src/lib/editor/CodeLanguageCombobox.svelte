<script lang="ts">
	import SingleSelectCombobox from '$lib/components/SingleSelectCombobox.svelte';
	import { m } from '$lib/paraglide/messages';
	import { highlightLanguageLabel } from '$lib/utils/lowlight';

	let {
		languages,
		defaultCodeLanguage,
		setCodeLanguage,
		class: className,
		inputClass
	}: {
		languages: readonly string[];
		defaultCodeLanguage: string;
		setCodeLanguage: (language: string) => void;
		class?: string;
		inputClass?: string;
	} = $props();
	const options = $derived(
		languages.map((language) => ({ label: highlightLanguageLabel(language), value: language }))
	);
</script>

<SingleSelectCombobox
	class={className}
	label={m.editor_choose_language()}
	labelHidden
	placeholder={m.editor_choose_language()}
	{options}
	value={defaultCodeLanguage}
	onchange={setCodeLanguage}
	compact
	{inputClass}
	matches={(option, query) => option.value.toLowerCase().includes(query)}
	emptyFilterFallback
/>
