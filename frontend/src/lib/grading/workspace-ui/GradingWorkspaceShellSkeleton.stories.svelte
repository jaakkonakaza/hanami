<script module>
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import GradingWorkspaceShellSkeleton from './GradingWorkspaceShellSkeleton.svelte';

	const { Story } = defineMeta({
		title: 'Grading/Workspace shell skeleton',
		component: GradingWorkspaceShellSkeleton,
		tags: ['autodocs']
	});
</script>

<Story name="Default" />
