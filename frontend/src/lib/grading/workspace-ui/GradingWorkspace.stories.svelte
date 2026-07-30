<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import GradingWorkspaceStoryHarness from './GradingWorkspaceStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Grading/Workspace',
		component: GradingWorkspaceStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Loaded group submission" />
<Story name="Finnish terminology" globals={{ locale: 'fi' }} />
