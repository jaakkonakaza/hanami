<script module>
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import StudentFeedbackSkeleton from './StudentFeedbackSkeleton.svelte';

	const { Story } = defineMeta({
		title: 'Feedback/Student feedback skeleton',
		component: StudentFeedbackSkeleton,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Default" />
