<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import ReviewFileSurfaceStoryHarness from './ReviewFileSurfaceStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Review/Document outline',
		component: ReviewFileSurfaceStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Mixed document" args={{ surface: 'outline', variant: 'default' }} />
<Story name="Empty document" args={{ surface: 'outline', variant: 'empty' }} />
