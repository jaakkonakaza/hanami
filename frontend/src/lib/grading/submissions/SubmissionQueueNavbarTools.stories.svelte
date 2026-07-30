<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import SubmissionQueueNavbarTools from './SubmissionQueueNavbarTools.svelte';

	const { Story } = defineMeta({
		title: 'Grading/Submission queue navbar tools',
		component: SubmissionQueueNavbarTools,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Ready" asChild>
	<nav class="flex h-14 items-center justify-end bg-primary-200 px-3">
		<SubmissionQueueNavbarTools readyCount={3} onAutoAssign={() => {}} onSendReady={() => {}} />
	</nav>
</Story>

<Story name="Empty" asChild>
	<nav class="flex h-14 items-center justify-end bg-primary-200 px-3">
		<SubmissionQueueNavbarTools readyCount={0} onAutoAssign={() => {}} onSendReady={() => {}} />
	</nav>
</Story>

<Story name="Pending" asChild>
	<nav class="flex h-14 items-center justify-end bg-primary-200 px-3">
		<SubmissionQueueNavbarTools readyCount={null} />
	</nav>
</Story>

<Story name="Sending" asChild>
	<nav class="flex h-14 items-center justify-end bg-primary-200 px-3">
		<SubmissionQueueNavbarTools
			readyCount={3}
			sendingAll
			onAutoAssign={() => {}}
			onSendReady={() => {}}
		/>
	</nav>
</Story>
