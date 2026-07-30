<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import VersionList from './VersionList.svelte';
	import type { SubmissionItem } from '$lib/submissions/model/submission-item';

	const items: SubmissionItem[] = [
		{
			value: '3',
			label: 'Submission 3 · 14:32',
			group: 'Today',
			points: 9,
			maxPoints: 10,
			isBest: true
		},
		{ value: '2', label: 'Submission 2 · 11:08', group: 'Today', points: 7, maxPoints: 10 },
		{ value: '1', label: 'Submission 1 · 16:45', group: 'Yesterday', points: 4, maxPoints: 10 }
	];

	const { Story } = defineMeta({
		title: 'Feedback/Version list',
		component: VersionList,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Grouped submissions" asChild>
	<div class="w-96 max-w-[90vw] rounded-xl border border-surface-300-700 bg-surface-50-950 p-3">
		<VersionList {items} value="3" placeholder="Filter submissions" onSelect={() => undefined} />
	</div>
</Story>
