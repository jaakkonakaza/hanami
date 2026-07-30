<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import GradingPanelsStoryHarness from './GradingPanelsStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Grading/Phrase bank',
		component: GradingPanelsStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Grouped phrases" args={{ surface: 'phrase-bank', variant: 'default' }} />
<Story name="Pending phrase" args={{ surface: 'phrase-bank', variant: 'pending' }} />
<Story name="Read-only" args={{ surface: 'phrase-bank', variant: 'readonly' }} />
