<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { DARK_CODE_THEMES, LIGHT_CODE_THEMES } from './code-themes';
	import CodeThemeSelect from './CodeThemeSelect.svelte';

	const { Story } = defineMeta({
		title: 'Settings/Code theme select',
		component: CodeThemeSelect,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Light and dark" asChild>
	<div class="grid w-[52rem] max-w-[94vw] gap-6 md:grid-cols-2">
		<CodeThemeSelect
			label="Light code theme"
			previewLabel="GitHub light theme preview"
			mode="light"
			value="github-light"
			options={LIGHT_CODE_THEMES}
			onchange={() => undefined}
		/>
		<CodeThemeSelect
			label="Dark code theme"
			previewLabel="Catppuccin dark theme preview"
			mode="dark"
			value="catppuccin-mocha"
			options={DARK_CODE_THEMES}
			onchange={() => undefined}
		/>
	</div>
</Story>
