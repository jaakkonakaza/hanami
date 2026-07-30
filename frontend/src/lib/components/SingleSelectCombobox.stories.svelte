<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import SingleSelectCombobox from './SingleSelectCombobox.svelte';

	const options = [
		{ value: 'unassigned', label: 'Unassigned' },
		{ value: 'ada', label: 'Ada Lovelace' },
		{ value: 'grace', label: 'Grace Hopper' },
		{ value: 'linus', label: 'Linus Torvalds' }
	];

	const { Story } = defineMeta({
		title: 'Components/Single-select combobox',
		component: SingleSelectCombobox,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="States" asChild>
	<div class="grid w-80 max-w-[90vw] gap-5">
		<SingleSelectCombobox
			label="Assigned grader"
			placeholder="Select a grader"
			{options}
			value="ada"
			onchange={() => undefined}
		/>
		<SingleSelectCombobox
			label="Compact grader"
			placeholder="Select a grader"
			{options}
			value=""
			compact
			onchange={() => undefined}
		/>
		<SingleSelectCombobox
			label="Disabled grader"
			placeholder="Select a grader"
			{options}
			value="grace"
			disabled
			onchange={() => undefined}
		/>
	</div>
</Story>
