<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import LanguageChips from './LanguageChips.svelte';

	const variants = ['queue', 'switcher', 'overview', 'submissions'] as const;

	const { Story } = defineMeta({
		title: 'Grading/Language chips',
		component: LanguageChips,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Variants" asChild>
	<div class="grid grid-cols-[auto_1fr] items-center gap-x-4 gap-y-3">
		{#each variants as variant (variant)}
			<span class="text-xs text-surface-600-400">{variant}</span>
			<div class="flex flex-wrap gap-1">
				<LanguageChips languages={['Java', 'Python']} {variant} />
			</div>
		{/each}
	</div>
</Story>
