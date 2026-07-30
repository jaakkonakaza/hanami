<script lang="ts">
	import StaffFeedbackPage from './StaffFeedbackPage.svelte';
	import ScrollRegion from '$lib/workspace/ScrollRegion.svelte';
	import { ToastState, setToastState } from '$lib/stores/toast.svelte';
	import { EMPTY_STAFF_FEEDBACK_DATA } from '$lib/feedback/model/staff-feedbacks';
	import type { StaffFeedbackDocumentSource } from '$lib/feedback/model/staff-feedbacks';
	import type { CourseStudent } from '$lib/course/model/student';

	setToastState(new ToastState());

	const defaultStudents: CourseStudent[] = [
		{
			id: 42,
			username: 'ada',
			fullName: 'Ada Lovelace',
			email: 'ada@example.test',
			studentId: 'A0000042',
			tagSlugs: ['en', 'cohort-a'],
			participantPageUrl: '/users/42'
		},
		{
			id: 43,
			username: 'grace',
			fullName: 'Grace Hopper',
			email: 'grace@example.test',
			studentId: 'A0000043',
			tagSlugs: ['en', 'needs-help'],
			participantPageUrl: '/users/43'
		},
		{
			id: 44,
			username: 'linus',
			fullName: 'Linus Torvalds',
			email: 'linus@example.test',
			studentId: 'A0000044',
			tagSlugs: ['fi'],
			participantPageUrl: '/users/44'
		}
	];
	const defaultDocuments: StaffFeedbackDocumentSource[] = [
		{
			id: 'ada-algorithms',
			studentId: 42,
			student: defaultStudents[0],
			title: 'Algorithm feedback',
			commentCount: 4,
			sharedWithStudent: true,
			updatedAtMillis: Date.parse('2026-07-16T09:30:00Z')
		},
		{
			id: 'grace-week-three',
			studentId: 43,
			student: defaultStudents[1],
			title: 'Week 3 notes',
			commentCount: 2,
			sharedWithStudent: false,
			updatedAtMillis: Date.parse('2026-07-15T14:10:00Z')
		}
	];

	let {
		documentNextCursor = null,
		documents = defaultDocuments,
		students = defaultStudents,
		rosterPending = false,
		regionHeight = null
	}: {
		documentNextCursor?: string | null;
		documents?: StaffFeedbackDocumentSource[];
		students?: CourseStudent[];
		rosterPending?: boolean;
		/** Wraps the page in a fixed-height ScrollRegion, like the app shell page region. */
		regionHeight?: number | null;
	} = $props();
	const course = {
		id: 7,
		slug: 'cs101',
		name: 'Data Structures',
		languages: ['en', 'fi'],
		highlightLanguages: ['python'],
		role: 'TEACHER' as const,
		available: true
	};
	const staff = $derived(
		rosterPending
			? {
					...EMPTY_STAFF_FEEDBACK_DATA,
					documents,
					documentNextCursor,
					aplusUrl: 'https://plus.example.test'
				}
			: {
					fetchedAtMillis: Date.parse('2026-07-16T09:30:00Z'),
					freshness: 'fresh' as const,
					refreshing: false,
					students,
					total: 18,
					documents,
					documentNextCursor,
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
					],
					aplusUrl: 'https://plus.example.test'
				}
	);
</script>

{#if regionHeight !== null}
	<div style={`height: ${regionHeight}px;`} class="flex min-h-0 flex-col">
		<ScrollRegion>
			<StaffFeedbackPage {course} {staff} {rosterPending} />
		</ScrollRegion>
	</div>
{:else}
	<StaffFeedbackPage {course} {staff} {rosterPending} />
{/if}
