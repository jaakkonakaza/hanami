<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import GradingPanelsStoryHarness from './GradingPanelsStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Grading/Applied panel',
		component: GradingPanelsStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="General and code feedback" args={{ surface: 'applied', variant: 'default' }} />
<Story name="Empty category" args={{ surface: 'applied', variant: 'empty' }} />
<Story name="Grade scale" args={{ surface: 'applied', variant: 'grade-scale' }} />
<Story name="Grade scale, unrated" args={{ surface: 'applied', variant: 'grade-scale-unrated' }} />
<Story name="Achievement levels" args={{ surface: 'applied', variant: 'levels' }} />
<Story name="Read-only" args={{ surface: 'applied', variant: 'readonly' }} />
