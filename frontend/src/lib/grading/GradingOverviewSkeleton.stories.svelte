<script module>
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import GradingOverviewSkeleton from './GradingOverviewSkeleton.svelte';

	const { Story } = defineMeta({
		title: 'Grading/Overview skeleton',
		component: GradingOverviewSkeleton,
		tags: ['autodocs']
	});
</script>

<Story name="Teacher" args={{ teacher: true }} />
<Story name="Assistant" args={{ teacher: false }} />
