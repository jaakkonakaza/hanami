<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import GradingWorkspaceSkeletonStoryHarness from './GradingWorkspaceSkeletonStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Grading/Workspace skeleton',
		component: GradingWorkspaceSkeletonStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story
	name="Submission files"
	args={{ filenames: ['src/shortest_path.py', 'src/priority_queue.py'] }}
/>
