<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { expect, screen } from 'storybook/test';
	import MultiSelectCombobox from './MultiSelectCombobox.svelte';

	const options = [
		{ value: 'python', label: 'Python', description: 'Python source files' },
		{ value: 'java', label: 'Java', description: 'Java source files' },
		{ value: 'scala', label: 'Scala', description: 'Scala source files' },
		{ value: 'kotlin', label: 'Kotlin', description: 'Kotlin source files' }
	];

	const { Story } = defineMeta({
		title: 'Components/Multi-select combobox',
		component: MultiSelectCombobox,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story
	name="Selected values"
	tags={['interactive']}
	asChild
	play={async ({ canvas, userEvent }) => {
		await userEvent.click(canvas.getByRole('combobox', { name: 'Submission languages' }));
		await expect(screen.getByRole('listbox')).toBeVisible();
	}}
>
	<div class="w-[28rem] max-w-[90vw]">
		<MultiSelectCombobox
			id="story-languages"
			label="Submission languages"
			placeholder="Add a language"
			{options}
			value={['python', 'java']}
			minimumSelected={1}
			removeLabel={(option) => `Remove ${option.label}`}
		/>
	</div>
</Story>
