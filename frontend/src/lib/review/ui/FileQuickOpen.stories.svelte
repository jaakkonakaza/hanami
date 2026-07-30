<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import FileQuickOpenStoryHarness from './FileQuickOpenStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Review/File quick open',
		component: FileQuickOpenStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Course files" asChild>
	<FileQuickOpenStoryHarness />
</Story>

<Story name="Filtered" asChild>
	<FileQuickOpenStoryHarness query="util" />
</Story>

<Story name="No matches" asChild>
	<FileQuickOpenStoryHarness query="missing" />
</Story>
