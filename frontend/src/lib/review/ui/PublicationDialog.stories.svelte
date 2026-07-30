<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import PublicationDialogStoryHarness from './PublicationDialogStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Review/Publication dialog',
		component: PublicationDialogStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Publish" asChild>
	<PublicationDialogStoryHarness targetPublished />
</Story>

<Story name="Unpublish" asChild>
	<PublicationDialogStoryHarness published targetPublished={false} />
</Story>

<Story name="Persistence failure" asChild>
	<PublicationDialogStoryHarness targetPublished saveFails />
</Story>

<Story name="Finnish confirmation" globals={{ locale: 'fi' }} asChild>
	<PublicationDialogStoryHarness targetPublished />
</Story>
