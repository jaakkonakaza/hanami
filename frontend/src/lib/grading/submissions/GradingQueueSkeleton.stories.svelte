<script module>
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import GradingQueueSkeleton from './GradingQueueSkeleton.svelte';

	const { Story } = defineMeta({
		title: 'Grading/Queue skeleton',
		component: GradingQueueSkeleton,
		tags: ['autodocs']
	});
</script>

<Story name="Default" />
