<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { WorkspaceNavbarViewModel } from '$lib/navbar/workspace-navbar';
	import ReviewNavbarContent from './ReviewNavbarContent.svelte';

	const data: Extract<WorkspaceNavbarViewModel, { kind: 'review' }> = {
		kind: 'review',
		studentId: '123456',
		studentName: 'Ada Lovelace',
		feedbacksBase: '/course/feedbacks',
		documents: [
			{
				id: 'week-3',
				studentId: 123456,
				student: null,
				title: 'Week 3 feedback',
				commentCount: 4,
				sharedWithStudent: true,
				updatedAtMillis: Date.UTC(2026, 6, 15)
			}
		],
		currentDocument: {
			id: 'week-3',
			title: 'Week 3 feedback',
			sharedWithStudent: true,
			updatedAtMillis: Date.UTC(2026, 6, 15)
		},
		hasMoreDocuments: false,
		documentsLoading: false,
		documentsLoadError: false,
		canUndo: false,
		canRedo: false
	};

	const { Story } = defineMeta({
		title: 'Review/Navbar',
		component: ReviewNavbarContent,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Actions" asChild>
	<nav class="flex h-14 items-center bg-primary-200 px-4">
		<ReviewNavbarContent {data} controller={null} part="actions" />
	</nav>
</Story>

<Story name="Tools" asChild>
	<nav class="flex h-14 items-center justify-end bg-primary-200 px-4">
		<ReviewNavbarContent {data} controller={null} part="tools" />
	</nav>
</Story>
