<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import StaffFeedbackPageStoryHarness from './StaffFeedbackPageStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Feedback/Staff browser',
		component: StaffFeedbackPageStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Students and feedback documents" />
