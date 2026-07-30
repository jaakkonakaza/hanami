<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import DefaultLanguageControl from './DefaultLanguageControl.svelte';

	const { Story } = defineMeta({
		title: 'Course/Default language control',
		component: DefaultLanguageControl,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="States" asChild>
	<div class="grid w-96 max-w-[90vw] gap-6">
		<DefaultLanguageControl
			id="default-language-story"
			label="Default language"
			hint="New rubric content starts in this language."
			languages={['en', 'fi', 'sv']}
			value="en"
			onValueChange={() => undefined}
		/>
		<DefaultLanguageControl
			id="default-language-disabled-story"
			label="Default language"
			hint="Language settings are locked while importing."
			languages={['en', 'fi']}
			value="fi"
			disabled
			onValueChange={() => undefined}
		/>
	</div>
</Story>
