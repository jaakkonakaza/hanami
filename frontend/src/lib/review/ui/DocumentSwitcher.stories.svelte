<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { ReviewDocumentSummary } from '$lib/review/review-workspace';
	import DocumentSwitcher from './DocumentSwitcher.svelte';

	const documents: ReviewDocumentSummary[] = [
		{
			id: 'review-1',
			studentId: 42,
			student: null,
			title: 'Week 1 feedback',
			commentCount: 4,
			sharedWithStudent: false,
			updatedAtMillis: Date.UTC(2026, 6, 15)
		},
		{
			id: 'review-2',
			studentId: 42,
			student: null,
			title: 'Final project',
			commentCount: 11,
			sharedWithStudent: true,
			updatedAtMillis: Date.UTC(2026, 6, 17)
		},
		{
			id: 'review-3',
			studentId: 42,
			student: null,
			title: '',
			commentCount: 0,
			sharedWithStudent: false,
			updatedAtMillis: Date.UTC(2026, 6, 14)
		}
	];

	const { Story } = defineMeta({
		title: 'Review/Document switcher',
		component: DocumentSwitcher,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Documents" asChild>
	<div class="flex min-h-96 w-[32rem] max-w-[94vw] items-start bg-primary-200 p-5">
		<DocumentSwitcher
			{documents}
			currentId="review-1"
			currentTitle="Week 1 feedback"
			currentShared={false}
			currentUpdatedAtMillis={Date.UTC(2026, 6, 15)}
			feedbacksBase="/o1/feedbacks"
			studentId="42"
		/>
	</div>
</Story>

<Story name="Unlisted current document" asChild>
	<div class="flex min-h-96 w-[32rem] max-w-[94vw] items-start bg-primary-200 p-5">
		<DocumentSwitcher
			{documents}
			currentId="new-draft"
			currentTitle=""
			currentShared={false}
			currentUpdatedAtMillis={null}
			feedbacksBase="/o1/feedbacks"
			studentId="42"
			hasMore
		/>
	</div>
</Story>
