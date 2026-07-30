<script lang="ts">
	import { onDestroy } from 'svelte';
	import { newAnnotation } from '$lib/annotations/annotations';
	import {
		AnnotationNavigationController,
		provideAnnotationNavigation
	} from '$lib/annotations/annotation-navigation.svelte';
	import { AssessmentState } from './assessment-state.svelte';
	import { ApplyController } from './apply-controller.svelte';
	import AppliedPanel from './AppliedPanel.svelte';
	import GradingFileCard from './GradingFileCard.svelte';
	import type { Rubric } from '$lib/grading/rubric-model';
	import { ReviewState } from '$lib/review/review-state.svelte';
	import { doc, helloBest, loadedFilesFor, week } from '$lib/review/test-fixtures';
	import { parseFileKey } from '$lib/submissions/model/file-ref';

	const categoryId = 'Category0001';
	const annotationId = 'GradingDraft';
	const rubric: Rubric = {
		title: 'Correctness',
		type: 'points',
		aggregation: 'sum',
		categories: [
			{
				id: categoryId,
				title: { en: 'Correctness' },
				maxPoints: 10,
				gradeScale: null,
				phrases: []
			}
		]
	};
	const ref = parseFileKey(helloBest);
	const loadedFile = loadedFilesFor({
		courseId: 7,
		weekId: ref.weekId,
		module: ref.module,
		exerciseId: ref.exerciseId,
		submissionId: ref.submissionId
	})[0];
	const draft = newAnnotation(
		{ startLine: 1, startColumn: 1, endLine: 1, endColumn: 8 },
		{ id: annotationId, categoryId }
	);
	const review = new ReviewState({
		courseId: 7,
		studentId: '42',
		lang: 'en',
		documentId: 'review-1',
		document: doc({ fileAnnotations: { [helloBest]: [draft] } }),
		initialFiles: [loadedFile],
		loadFiles: async () => [loadedFile],
		saveDocument: async () => ({ success: true, documentId: 'review-1' })
	});
	review.setTree([week()], true);
	review.openKeys.add(helloBest);
	const astate = new AssessmentState({
		courseId: 7,
		exerciseId: 101,
		studentId: 42,
		submissionId: ref.submissionId,
		memberIds: [42],
		rubric,
		initialFeedbackLanguage: 'en',
		feedbackLanguages: ['en'],
		review,
		save: async () => ({
			success: true,
			revision: '00000000-0000-4000-8000-000000000001'
		})
	});
	astate.seed(null);
	const controller = new ApplyController({ review, astate, cardApi: () => undefined });
	const navigation = provideAnnotationNavigation(new AnnotationNavigationController());

	onDestroy(() => {
		astate.dispose();
		review.dispose();
	});
</script>

<button
	type="button"
	onclick={() => void navigation.revealRailEntry(annotationId, { focus: true })}
>
	Focus draft
</button>

{#if review.openFileViews[0]}
	<GradingFileCard
		{review}
		view={review.openFileViews[0]}
		{rubric}
		lang="en"
		readonly={false}
		activeCategoryId={categoryId}
		externalCategoryId={categoryId}
		onSelectionChange={() => undefined}
		onSelectPhrase={() => undefined}
	/>
{/if}

<AppliedPanel
	category={rubric.categories[0]}
	{rubric}
	{astate}
	{controller}
	lang="en"
	editCodeComments
	onJumpToAnnotation={() => undefined}
/>
