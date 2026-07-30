<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import ReviewSecondaryControlsStoryHarness from './ReviewSecondaryControlsStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Review/Mobile bar',
		component: ReviewSecondaryControlsStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story
	name="Review actions"
	args={{ surface: 'mobile' }}
	globals={{ viewport: { value: 'mobile1', isRotated: false } }}
/>
