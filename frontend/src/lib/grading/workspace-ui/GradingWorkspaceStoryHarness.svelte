<script lang="ts">
	import { loadedFilesFor, week } from '$lib/review/test-fixtures';
	import type { Rubric } from '$lib/grading/rubric-model';
	import type { ExerciseScope, GradingQueueEntry } from '$lib/grading/queue';
	import type { InitialGradingStudent } from '$lib/grading/workspace';
	import GradingWorkspace from './GradingWorkspace.svelte';
	import { SaveStatusState, setSaveStatusState } from '$lib/stores/save-status.svelte';

	setSaveStatusState(new SaveStatusState());

	const rubric: Rubric = {
		title: 'Graph algorithms',
		type: 'points',
		aggregation: 'sum',
		categories: [
			{
				id: 'correctness',
				title: { en: 'Correctness', fi: 'Oikeellisuus' },
				maxPoints: 6,
				phrases: [
					{
						id: 'priority-invariant',
						points: 2,
						tone: 'good',
						group: { en: 'Algorithm', fi: 'Algoritmi' },
						text: {
							en: 'The priority queue invariant is maintained.',
							fi: 'Prioriteettijonon invariantti säilyy.'
						}
					},
					{
						id: 'empty-graph',
						points: -1,
						tone: 'improve',
						group: { en: 'Edge cases', fi: 'Reunatapaukset' },
						text: {
							en: 'Handle an empty graph explicitly.',
							fi: 'Käsittele tyhjä verkko eksplisiittisesti.'
						}
					}
				]
			},
			{
				id: 'quality',
				title: { en: 'Code quality', fi: 'Koodin laatu' },
				maxPoints: 4,
				gradeScale: null,
				phrases: []
			}
		]
	};
	const scope: ExerciseScope = {
		weekId: 1,
		module: 'exercise1',
		submittableFileNames: ['hello.py']
	};
	const entry: GradingQueueEntry = {
		studentId: 42,
		submissionId: 5002,
		submissionTime: '2025-07-22T10:00:00Z',
		autoGrade: 8,
		submissionTags: ['late', 'resubmission'],
		languageTags: ['en'],
		claimedTagSlugs: ['cohort-a'],
		assessmentStatus: 'DRAFT',
		assessmentPoints: 7,
		graderUserId: 9,
		members: [
			{
				id: 42,
				fullName: 'Ada Lovelace'
			},
			{
				id: 43,
				fullName: 'Grace Hopper'
			}
		],
		assigneeUserId: 9,
		gradingMode: 'AUTOMATIC'
	};
	const initialFiles = loadedFilesFor({
		courseId: 7,
		weekId: 1,
		module: 'exercise1',
		exerciseId: 101,
		submissionId: 5002
	});
	const initialStudent: InitialGradingStudent = {
		studentId: 42,
		submissionId: 5002,
		status: 'ready',
		initialFiles,
		data: {
			assessment: null,
			lockedByOtherGrader: false,
			submission: {
				grade: 8,
				maxPoints: 10,
				status: 'ready',
				htmlUrl: 'https://plus.example.test/submissions/5002',
				fileCount: 1,
				autoFeedback: '<p>All automated checks passed except the empty graph case.</p>',
				submitters: [42, 43],
				submissionTags: entry.submissionTags
			}
		}
	};
</script>

<div class="h-[52rem] min-w-[72rem] overflow-hidden bg-surface-50-950">
	<GradingWorkspace
		courseId={7}
		exerciseId={101}
		lang="en"
		rubricLang="en"
		rubricLanguages={['en', 'fi']}
		{rubric}
		{scope}
		weeks={[week()]}
		{entry}
		{initialStudent}
		entryIndex={0}
		isTeacher
		initialStepRaw="0"
		layout={{ columnLeftPercent: 22, filesPercent: 46, asideWidth: 390 }}
		onEntryUpdate={() => undefined}
	/>
</div>
