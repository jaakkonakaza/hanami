<script lang="ts">
	import type { ReviewDocumentSummary, ReviewStudentList } from '$lib/review/review-workspace';
	import StudentSwitcher from './StudentSwitcher.svelte';
	import { ToastState, setToastState } from '$lib/stores/toast.svelte';

	setToastState(new ToastState());
	let { total = 18, withReturnFocus = false }: { total?: number; withReturnFocus?: boolean } =
		$props();
	let returnFocus = $state<HTMLElement | null>(null);
	const data = $derived<ReviewStudentList>({
		fetchedAtMillis: Date.parse('2026-07-16T09:30:00Z'),
		freshness: 'fresh',
		refreshing: false,
		students: [
			{
				id: 42,
				username: 'ada',
				fullName: 'Ada Lovelace',
				email: 'ada@example.test',
				studentId: 'A0000042',
				tagSlugs: ['en', 'cohort-a'],
				participantPageUrl: null
			},
			{
				id: 43,
				username: 'grace',
				fullName: 'Grace Hopper',
				email: 'grace@example.test',
				studentId: 'A0000043',
				tagSlugs: ['en', 'needs-help'],
				participantPageUrl: null
			},
			{
				id: 44,
				username: 'linus',
				fullName: null,
				email: 'linus@example.test',
				studentId: 'A0000044',
				tagSlugs: ['fi'],
				participantPageUrl: null
			}
		],
		total,
		filters: { languages: ['en', 'fi'], tags: ['cohort-a'] },
		activeTags: ['cohort-a'],
		defaultTag: 'cohort-a',
		userTags: [
			{
				slug: 'en',
				name: 'English',
				description: 'English-language students',
				color: '#315c8c',
				fontWhite: true
			},
			{
				slug: 'fi',
				name: 'Finnish',
				description: 'Finnish-language students',
				color: '#f2c94c',
				fontWhite: false
			},
			{
				slug: 'cohort-a',
				name: 'Cohort A',
				description: 'Monday cohort',
				color: '#a8557f',
				fontWhite: true
			},
			{
				slug: 'needs-help',
				name: 'Needs help',
				description: 'Follow up',
				color: '#e06c5f',
				fontWhite: false
			}
		]
	});
	const documents: ReviewDocumentSummary[] = [
		{
			id: 'round-1',
			studentId: 42,
			student: null,
			title: 'Round 1 feedback',
			commentCount: 4,
			sharedWithStudent: false,
			updatedAtMillis: Date.parse('2026-07-16T09:30:00Z')
		}
	];
</script>

{#if withReturnFocus}
	<button type="button" bind:this={returnFocus}>Student switcher trigger</button>
{/if}

<StudentSwitcher
	{data}
	courseId={7}
	slug="cs101"
	currentStudentId="42"
	{documents}
	currentDocumentId="round-1"
	onclose={() => undefined}
	returnFocus={withReturnFocus ? returnFocus : null}
/>
