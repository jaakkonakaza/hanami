<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import type { Course } from '$lib/course/model/course';
	import type { CodeQuestionList } from './model';
	import CodeQuestionListPage from './CodeQuestionListPage.svelte';

	const course = {
		id: 1,
		slug: 'programming-2026',
		name: 'Programming 2026',
		languages: ['en', 'fi'],
		highlightLanguages: ['python', 'java'],
		role: 'STUDENT',
		available: true
	} satisfies Course;

	const studentList = {
		nextCursor: null,
		items: [
			{
				id: 'Ab3dEf6hIj9K',
				studentUserId: 12,
				studentUsername: 'student',
				studentName: 'Stacy Student',
				participantPageUrl: null,
				title: 'Why does this loop stop early?',
				fileCount: 3,
				questionCount: 2,
				contentBytes: 8400,
				createdAtMillis: Date.UTC(2026, 6, 22),
				updatedAtMillis: Date.UTC(2026, 6, 22),
				expiresAtMillis: Date.UTC(2026, 7, 21)
			}
		]
	} satisfies CodeQuestionList;

	const staffList = {
		...studentList,
		items: [
			{
				...studentList.items[0],
				participantPageUrl: 'https://plus.example/participants/12'
			},
			{
				...studentList.items[0],
				id: 'Lm4nOp7qRs0T',
				studentUserId: 13,
				studentUsername: 'frida',
				studentName: 'Frida Finnish',
				title: 'Advice on data structures',
				fileCount: 8,
				questionCount: 4
			}
		]
	} satisfies CodeQuestionList;

	const { Story } = defineMeta({
		title: 'Code questions/List page',
		component: CodeQuestionListPage,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story
	name="Student requests"
	args={{ course, list: studentList, aplusUrl: 'https://plus.example' }}
/>
<Story
	name="Staff table"
	args={{
		course: { ...course, role: 'ASSISTANT' },
		list: staffList,
		aplusUrl: 'https://plus.example'
	}}
/>
<Story
	name="Empty student state"
	args={{ course, list: { items: [], nextCursor: null }, aplusUrl: 'https://plus.example' }}
/>
