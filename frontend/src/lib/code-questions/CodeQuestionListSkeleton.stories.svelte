<script module>
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import CodeQuestionListSkeleton from './CodeQuestionListSkeleton.svelte';

	const { Story } = defineMeta({
		title: 'Code questions/List skeleton',
		component: CodeQuestionListSkeleton,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Student cards" args={{ staff: false }} />
<Story name="Staff table" args={{ staff: true }} />
