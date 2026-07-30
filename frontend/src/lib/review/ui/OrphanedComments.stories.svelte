<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import ReviewSecondaryControlsStoryHarness from './ReviewSecondaryControlsStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Review/Orphaned comments',
		component: ReviewSecondaryControlsStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Multiple files" args={{ surface: 'orphaned' }} />
