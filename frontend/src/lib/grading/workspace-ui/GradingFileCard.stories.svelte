<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import GradingFileCardStoryHarness from './GradingFileCardStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Grading/File card',
		component: GradingFileCardStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Categorized annotation" args={{ variant: 'code' }} />
<Story name="Image submission" args={{ variant: 'image' }} />
<Story name="Download submission" args={{ variant: 'download' }} />
<Story name="Load error" args={{ variant: 'error' }} />
<Story name="Read-only" args={{ variant: 'readonly' }} />
