<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import GraderAssignmentFields from './GraderAssignmentFields.svelte';

	const grader = {
		userId: 42,
		languages: ['en'],
		feedbackTags: ['cohort-a'],
		gradingTags: ['needs-help']
	};
	const languageOptions = [
		{ value: 'en', label: 'English' },
		{ value: 'fi', label: 'Finnish' },
		{ value: 'sv', label: 'Swedish' }
	];
	const visibleTags = [
		{
			slug: 'cohort-a',
			name: 'Cohort A',
			description: 'Monday cohort',
			color: '#315c8c',
			fontWhite: true
		},
		{
			slug: 'needs-help',
			name: 'Needs help',
			description: 'Follow up with this student',
			color: '#f2c94c',
			fontWhite: false
		}
	];

	const { Story } = defineMeta({
		title: 'Course/Grader assignment fields',
		component: GraderAssignmentFields,
		tags: ['autodocs'],
		parameters: {
			layout: 'centered',
			docs: {
				description: {
					component:
						'Shared language, feedback-tag, and grading-tag assignment fields for one configured grader. Course forms own the grader row and persistence; this component keeps the three assignment controls consistent.'
				}
			}
		},
		args: {
			idPrefix: 'story-grader',
			grader,
			graderName: 'Ada Lovelace',
			languageOptions,
			visibleTags,
			languagePlaceholder: 'Add language',
			tagPlaceholder: 'Add tag',
			onChange: () => undefined,
			class: 'grid w-[58rem] max-w-[94vw] gap-3 md:grid-cols-3'
		}
	});
</script>

<Story name="Configured grader" />
<Story
	name="Unassigned grader"
	args={{ grader: { userId: 42, languages: [], feedbackTags: [], gradingTags: [] } }}
/>
<Story name="Disabled" args={{ disabled: true }} />
