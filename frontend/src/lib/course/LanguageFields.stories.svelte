<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import LanguageFields from './LanguageFields.svelte';

	const { Story } = defineMeta({
		title: 'Course/Language fields',
		component: LanguageFields,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Configured" asChild>
	<div
		class="grid w-[30rem] max-w-[90vw] gap-5 rounded-xl border border-surface-300-700 bg-surface-50-950 p-5"
	>
		<LanguageFields
			idPrefix="story-course"
			languages={['en', 'fi', 'sv']}
			onValueChange={() => undefined}
		/>
	</div>
</Story>
