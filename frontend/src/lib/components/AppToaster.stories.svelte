<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import AppToasterStoryHarness from './AppToasterStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Components/App toaster',
		component: AppToasterStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Notification types" />
