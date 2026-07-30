<script module>
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import FeedbackWorkspaceSkeleton from './FeedbackWorkspaceSkeleton.svelte';

	const { Story } = defineMeta({
		title: 'Feedback/Workspace skeleton',
		component: FeedbackWorkspaceSkeleton,
		tags: ['autodocs']
	});
</script>

<Story name="Default" />
