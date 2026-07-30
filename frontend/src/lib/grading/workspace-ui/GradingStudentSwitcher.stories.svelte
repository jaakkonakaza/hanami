<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import GradingStudentSwitcher from './GradingStudentSwitcher.svelte';
	import type { GradingQueueEntry } from '$lib/grading/queue';

	const entry = (
		studentId: number,
		fullName: string,
		overrides: Partial<GradingQueueEntry> = {}
	): GradingQueueEntry => ({
		studentId,
		submissionId: studentId + 1000,
		submissionTime: '2026-07-17T10:00:00Z',
		autoGrade: null,
		submissionTags: [],
		languageTags: [],
		claimedTagSlugs: [],
		assessmentStatus: null,
		assessmentPoints: null,
		graderUserId: null,
		members: [{ id: studentId, fullName }],
		assigneeUserId: null,
		gradingMode: 'AUTOMATIC',
		...overrides
	});

	const entries = [
		entry(42, 'Ada Lovelace', {
			assessmentStatus: 'DRAFT',
			assessmentPoints: 7,
			submissionTags: ['late'],
			languageTags: ['en'],
			members: [{ id: 42, fullName: 'Ada Lovelace' }]
		}),
		entry(43, 'Edsger Dijkstra', {
			assessmentStatus: 'READY',
			assessmentPoints: 9,
			languageTags: ['en', 'fi'],
			members: [
				{ id: 43, fullName: 'Edsger Dijkstra' },
				{ id: 44, fullName: 'Grace Hopper' }
			]
		}),
		entry(45, 'Barbara Liskov', { assessmentStatus: 'SENT', assessmentPoints: 10 }),
		entry(46, 'Donald Knuth')
	];
	const summary = { total: 4, unassigned: 4, draft: 1, ready: 1, sent: 1 };

	const { Story } = defineMeta({
		title: 'Grading/Student switcher',
		component: GradingStudentSwitcher,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Teacher queue" asChild>
	<GradingStudentSwitcher
		{entries}
		currentStudentId={42}
		query=""
		total={4}
		{summary}
		onQueryChange={() => undefined}
		onLoadMore={() => undefined}
		onRetrySearch={() => undefined}
		onSelect={async () => true}
		exerciseName="Graph algorithms"
		isTeacher
		sending={false}
		batchResults={null}
		batchError={false}
		onSendReady={() => undefined}
		onclose={() => undefined}
	/>
</Story>

<Story name="Preparing student" asChild>
	<GradingStudentSwitcher
		{entries}
		currentStudentId={42}
		query=""
		total={4}
		{summary}
		onQueryChange={() => undefined}
		onLoadMore={() => undefined}
		onRetrySearch={() => undefined}
		onSelect={async () => true}
		loading
		exerciseName="Graph algorithms"
		isTeacher
		sending={false}
		batchResults={null}
		batchError={false}
		onSendReady={() => undefined}
		onclose={() => undefined}
	/>
</Story>

<Story name="Sending with partial result" asChild>
	<GradingStudentSwitcher
		{entries}
		currentStudentId={43}
		query=""
		total={4}
		{summary}
		onQueryChange={() => undefined}
		onLoadMore={() => undefined}
		onRetrySearch={() => undefined}
		onSelect={async () => true}
		exerciseName="Graph algorithms"
		isTeacher
		sending
		batchResults={{ sent: 1, warning: 1, failed: 1 }}
		batchError={false}
		onSendReady={() => undefined}
		onclose={() => undefined}
	/>
</Story>

<Story name="Assistant queue" asChild>
	<GradingStudentSwitcher
		{entries}
		currentStudentId={45}
		query=""
		total={4}
		{summary}
		onQueryChange={() => undefined}
		onLoadMore={() => undefined}
		onRetrySearch={() => undefined}
		onSelect={async () => true}
		exerciseName="Graph algorithms"
		isTeacher={false}
		sending={false}
		batchResults={null}
		batchError={false}
		onSendReady={() => undefined}
		onclose={() => undefined}
	/>
</Story>
