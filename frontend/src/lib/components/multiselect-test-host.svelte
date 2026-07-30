<script lang="ts">
	import MultiSelectCombobox from './MultiSelectCombobox.svelte';

	let {
		initial = [] as string[],
		allowCustomValue = false,
		minimumSelected = 0
	}: {
		initial?: string[];
		allowCustomValue?: boolean;
		minimumSelected?: number;
	} = $props();

	let value = $derived([...initial]);
</script>

<div data-testid="selected-count">{value.length}</div>
<div data-testid="selected-values">{value.join(',')}</div>

<MultiSelectCombobox
	id="languages-test"
	label="Languages"
	placeholder="Add language"
	options={[
		{ value: 'en', label: 'English', description: 'Primary instruction language' },
		{ value: 'fi', label: 'Finnish' },
		{ value: 'sv', label: 'Swedish' }
	]}
	bind:value
	{allowCustomValue}
	{minimumSelected}
	sanitizeValue={(candidate) => candidate.trim().toLowerCase()}
	validateCustomValue={(candidate) => /^[a-z]{2,20}$/.test(candidate)}
	customValueLabel={(candidate) => `Press Enter to add ${candidate}`}
	noResultsLabel="No matching options"
	removeLabel={(option) => `Remove ${option.label}`}
/>
