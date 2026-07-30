<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import SaveStatusIndicatorStoryHarness from './SaveStatusIndicatorStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Components/Save status indicator',
		component: SaveStatusIndicatorStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Idle" args={{ status: 'idle' }} />
<Story name="Unsaved" args={{ status: 'unsaved' }} />
<Story name="Saving" args={{ status: 'saving' }} />
<Story name="Saved" args={{ status: 'saved' }} />
<Story name="Error" args={{ status: 'error' }} />
<Story name="Conflict" args={{ status: 'conflict' }} />
