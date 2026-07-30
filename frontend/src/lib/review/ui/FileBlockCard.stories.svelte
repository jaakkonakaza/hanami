<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import ReviewFileSurfaceStoryHarness from './ReviewFileSurfaceStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Review/File block card',
		component: ReviewFileSurfaceStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Ready with annotation" args={{ surface: 'file-card', variant: 'default' }} />
<Story name="Collapsed" args={{ surface: 'file-card', variant: 'collapsed' }} />
<Story name="Load error" args={{ surface: 'file-card', variant: 'error' }} />
<Story name="External comments" args={{ surface: 'file-card', variant: 'external' }} />
