<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import TreeSettingsStoryHarness from './TreeSettingsStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Review/Tree settings',
		component: TreeSettingsStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Defaults" asChild>
	<TreeSettingsStoryHarness />
</Story>

<Story name="Custom filters" asChild>
	<TreeSettingsStoryHarness
		initial={{
			view: 'assignment',
			sort: 'latest',
			hideNoSubmissions: true,
			onlyCommented: true
		}}
		emptyFileCount={3}
	/>
</Story>
