<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import LabeledTextarea from './LabeledTextarea.svelte';

	const { Story } = defineMeta({
		title: 'Components/Labeled textarea',
		component: LabeledTextarea,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="States" asChild>
	<div class="grid w-[36rem] max-w-[90vw] gap-5">
		<LabeledTextarea
			label="Staff notes"
			value="The submission uses a clear recursive structure."
			hint="Only course staff can see these notes."
		/>
		<LabeledTextarea
			label="Feedback"
			value="Please explain why the base case terminates."
			error="Feedback must be available in every rubric language."
		/>
		<LabeledTextarea label="Read-only feedback" value="Already published" disabled />
	</div>
</Story>
