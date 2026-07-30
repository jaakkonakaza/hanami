<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import ConfirmDialog from './ConfirmDialog.svelte';

	const { Story } = defineMeta({
		title: 'Components/Confirm dialog',
		component: ConfirmDialog,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Default" asChild>
	<ConfirmDialog
		title="Discard changes?"
		description="Your unsaved rubric changes will be lost."
		confirmLabel="Discard changes"
		onconfirm={() => undefined}
		onclose={() => undefined}
	/>
</Story>

<Story name="Destructive" asChild>
	<ConfirmDialog
		title="Delete rubric?"
		description="This removes the rubric and its grading phrases."
		confirmLabel="Delete rubric"
		danger
		onconfirm={() => undefined}
		onclose={() => undefined}
	>
		<p class="text-sm text-surface-700-300">
			Students who were already graded keep their feedback.
		</p>
	</ConfirmDialog>
</Story>

<Story name="Busy" asChild>
	<ConfirmDialog
		title="Delete rubric?"
		description="This removes the rubric and its grading phrases."
		confirmLabel="Deleting…"
		danger
		busy
		onconfirm={() => undefined}
		onclose={() => undefined}
	/>
</Story>
