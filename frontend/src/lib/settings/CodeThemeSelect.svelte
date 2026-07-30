<script lang="ts">
	import MoonIcon from '@lucide/svelte/icons/moon';
	import SunIcon from '@lucide/svelte/icons/sun';
	import SingleSelectCombobox from '$lib/components/SingleSelectCombobox.svelte';
	import type { DarkCodeTheme, LightCodeTheme } from '$lib/settings/code-themes';
	import CodeThemePreview from './CodeThemePreview.svelte';

	type CodeTheme = LightCodeTheme | DarkCodeTheme;

	let {
		label,
		previewLabel,
		mode,
		value,
		options,
		onchange
	}: {
		label: string;
		previewLabel: string;
		mode: 'light' | 'dark';
		value: CodeTheme;
		options: ReadonlyArray<{ value: CodeTheme; label: string }>;
		onchange: (value: CodeTheme) => void;
	} = $props();

	const LabelIcon = $derived(mode === 'light' ? SunIcon : MoonIcon);
</script>

<div class="min-w-0">
	<SingleSelectCombobox
		{label}
		placeholder={label}
		options={options as ReadonlyArray<{ value: string; label: string }>}
		{value}
		onchange={(selected) => {
			if (selected !== value) onchange(selected as CodeTheme);
		}}
		readonlyInput
		labelClass="mb-2 flex items-center gap-2 text-surface-600"
		controlClass="mt-2"
	>
		{#snippet labelContent()}
			<LabelIcon class="size-4" aria-hidden="true" />
			{label}
		{/snippet}
		{#snippet beforeControl()}
			<CodeThemePreview theme={value} label={previewLabel} />
		{/snippet}
	</SingleSelectCombobox>
</div>
