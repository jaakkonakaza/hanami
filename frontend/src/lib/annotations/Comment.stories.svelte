<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import CommentStoryHarness from './CommentStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Annotations/Comment',
		component: CommentStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story
	name="Review comment"
	play={async ({ canvas, userEvent }) => {
		await userEvent.click(
			await canvas.findByRole('textbox', {
				name: 'Write a comment…'
			})
		);
	}}
/>
<Story name="Staff-only" args={{ staffOnly: true }} />
<Story name="Grading comment" args={{ grading: true, tone: 'good' }} />
