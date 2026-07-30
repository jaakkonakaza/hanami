<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import GradingSubmissionsNavbarContent from './GradingSubmissionsNavbarContent.svelte';

	const submissions = {
		kind: 'grading-submissions' as const,
		slug: 'test-course',
		exerciseId: 22,
		readyCount: 3,
		autoAssignDisabled: false,
		sendDisabled: false,
		sendingAll: false,
		readOnly: false,
		options: [
			{ value: '18', label: 'Python data pipeline' },
			{ value: '22', label: 'Scala workflow' },
			{ value: '27', label: 'Signal Lost capstone' }
		]
	};

	const { Story } = defineMeta({
		title: 'Grading/Submissions navbar',
		component: GradingSubmissionsNavbarContent,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Exercise picker" asChild>
	<nav class="flex h-14 items-center bg-primary-200 px-4">
		<GradingSubmissionsNavbarContent data={submissions} controller={null} part="actions" />
	</nav>
</Story>

<Story name="Queue tools" asChild>
	<nav class="flex h-14 items-center justify-end bg-primary-200 px-4">
		<GradingSubmissionsNavbarContent data={submissions} controller={null} part="tools" />
	</nav>
</Story>
