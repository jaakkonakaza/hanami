<script lang="ts">
	import CodeLanguageCombobox from './CodeLanguageCombobox.svelte';

	type Control = {
		position: number;
		language: string;
		top: number;
		left: number;
	};

	let {
		controls,
		languages,
		onLanguageChange
	}: {
		controls: Control[];
		languages: readonly string[];
		onLanguageChange: (position: number, language: string) => void;
	} = $props();
</script>

{#each controls as control (control.position)}
	<div
		class="code-language-overlay absolute z-20"
		style={`top:${control.top}px; left:${control.left}px;`}
	>
		{#key control.language}
			<CodeLanguageCombobox
				{languages}
				defaultCodeLanguage={control.language}
				setCodeLanguage={(language) => onLanguageChange(control.position, language)}
				class="w-auto"
				inputClass="text-xs! text-[var(--syntax-foreground)]! placeholder:text-[var(--syntax-foreground)]!"
			/>
		{/key}
	</div>
{/each}

<style>
	.code-language-overlay {
		height: 1.125rem;
		line-height: 1;
		opacity: 0.72;
		transition: opacity 120ms ease;
	}

	.code-language-overlay:hover,
	.code-language-overlay:focus-within {
		opacity: 1;
	}

	.code-language-overlay :global([data-scope='combobox']) {
		width: max-content !important;
		margin: 0;
		line-height: 1;
	}

	.code-language-overlay :global([data-scope='combobox'] [data-part='control']) {
		height: 1.125rem;
		min-height: 0;
		display: inline-flex !important;
		align-items: center !important;
		width: max-content !important;
		border: 0 !important;
		background: transparent !important;
		padding: 0;
		box-shadow: none !important;
	}

	.code-language-overlay :global([data-scope='combobox'] [data-part='input']) {
		height: 1.125rem;
		min-height: 0;
		flex: 0 0 auto !important;
		width: auto !important;
		border: 0 !important;
		background: transparent !important;
		padding: 0 0.125rem;
		field-sizing: content;
		line-height: 1 !important;
		box-shadow: none !important;
	}

	.code-language-overlay :global([data-scope='combobox'] [data-part='trigger']) {
		position: static !important;
		top: auto !important;
		right: auto !important;
		height: 1.125rem;
		min-height: 0;
		display: inline-flex !important;
		flex: 0 0 auto !important;
		align-items: center !important;
		align-self: center !important;
		justify-content: center !important;
		border: 0 !important;
		background: transparent !important;
		padding: 0;
		color: var(--color-surface-500);
		box-shadow: none !important;
		transform: none !important;
		opacity: 0.7;
	}

	.code-language-overlay :global([data-scope='combobox'] [data-part='trigger'] svg) {
		display: block;
		width: 0.625rem;
		height: 0.625rem;
	}
</style>
