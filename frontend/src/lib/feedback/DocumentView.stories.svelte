<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import DocumentViewStoryHarness from './DocumentViewStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Feedback/Document view',
		component: DocumentViewStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Mixed shared feedback" />
