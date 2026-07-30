<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { DARK_CODE_THEMES, LIGHT_CODE_THEMES } from './code-themes';
	import CodeThemePreview from './CodeThemePreview.svelte';

	const { Story } = defineMeta({
		title: 'Settings/Code theme preview',
		component: CodeThemePreview,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Theme catalogue" asChild>
	<div class="grid w-[54rem] max-w-[94vw] gap-6 md:grid-cols-2">
		<section class="grid gap-3">
			<h2 class="text-sm font-semibold">Light themes</h2>
			{#each LIGHT_CODE_THEMES as theme (theme.value)}
				<CodeThemePreview theme={theme.value} label={`${theme.label} light theme`} />
			{/each}
		</section>
		<section class="grid gap-3">
			<h2 class="text-sm font-semibold">Dark themes</h2>
			{#each DARK_CODE_THEMES as theme (theme.value)}
				<CodeThemePreview theme={theme.value} label={`${theme.label} dark theme`} />
			{/each}
		</section>
	</div>
</Story>
