<script lang="ts">
	import { onDestroy, untrack } from 'svelte';
	import { newAnnotation } from '$lib/annotations/annotations';
	import { ReviewState } from '$lib/review/review-state.svelte';
	import { doc, helloBest } from '$lib/review/test-fixtures';
	import type { Rubric, RubricCategory, RubricColumn } from '$lib/grading/rubric-model';
	import AppliedPanel from './AppliedPanel.svelte';
	import { ApplyController } from './apply-controller.svelte';
	import { AssessmentState } from './assessment-state.svelte';
	import FinalizePanel from './FinalizePanel.svelte';
	import PhraseBank from './PhraseBank.svelte';
	import { serverSanitizedHtml } from '$lib/html/sanitized-html';

	type Surface = 'finalize' | 'phrase-bank' | 'applied';
	type Variant =
		| 'default'
		| 'loading'
		| 'error'
		| 'save-error'
		| 'feedback-too-large'
		| 'reconciliation-warning'
		| 'sent'
		| 'locked'
		| 'conflict'
		| 'sending-conflict'
		| 'group'
		| 'pending'
		| 'empty'
		| 'readonly'
		| 'grade-scale'
		| 'grade-scale-unrated'
		| 'levels'
		| 'incomplete';

	let { surface, variant = 'default' }: { surface: Surface; variant?: Variant } = $props();
	const selectedSurface = untrack(() => surface);
	const selectedVariant = untrack(() => variant);
	const showsLevels = selectedVariant === 'levels';
	const rated = selectedVariant !== 'incomplete' && selectedVariant !== 'grade-scale-unrated';
	const categoryIds = {
		correctness: 'Category0001',
		quality: 'Category0002',
		structure: 'Category0003'
	} as const;
	const phraseIds = {
		priorityInvariant: 'Phrase000001',
		emptyGraph: 'Phrase000002',
		clearNames: 'Phrase000003'
	} as const;
	const levelIds = {
		developing: 'Level0000001',
		meets: 'Level0000002',
		exceeds: 'Level0000003'
	} as const;
	const appliedItemId = 'Item00000001';

	const levelColumns: RubricColumn[] = [
		{ id: 'developing', title: { en: 'Developing', fi: 'Kehittyvä' }, fraction: 0 },
		{ id: 'meets', title: { en: 'Meets', fi: 'Tavoitteen mukainen' }, fraction: 50 },
		{ id: 'exceeds', title: { en: 'Exceeds', fi: 'Ylittää tavoitteen' }, fraction: 100 }
	];

	const structure: RubricCategory = {
		id: categoryIds.structure,
		title: { en: 'Structure', fi: 'Rakenne' },
		maxPoints: 2,
		gradeScale: null,
		phrases: [],
		levels: [
			{
				id: levelIds.developing,
				columnId: 'developing',
				descriptor: {
					en: 'The search and the queue are tangled in one function.',
					fi: 'Haku ja jono ovat sekaisin yhdessä funktiossa.'
				}
			},
			{
				id: levelIds.meets,
				columnId: 'meets',
				descriptor: {
					en: 'The queue is a separate unit with a clear interface.',
					fi: 'Jono on erillinen yksikkö, jolla on selkeä rajapinta.'
				}
			},
			{
				id: levelIds.exceeds,
				columnId: 'exceeds',
				descriptor: {
					en: 'Every part can be tested and replaced on its own.',
					fi: 'Jokainen osa on erikseen testattavissa ja korvattavissa.'
				}
			}
		]
	};

	/** The multi-step surfaces (finalize, phrase bank) always exercise the points-mode rubric; only
	 *  the applied panel switches to a scale or matrix rubric for its dedicated story variants. */
	const pointsRubric: Rubric = {
		title: 'Graph algorithms',
		type: 'points',
		aggregation: 'sum',
		categories: [
			{
				id: categoryIds.correctness,
				title: { en: 'Correctness', fi: 'Oikeellisuus' },
				maxPoints: 6,
				gradeScale: null,
				phrases: [
					{
						id: phraseIds.priorityInvariant,
						points: 2,
						tone: 'good',
						group: { en: 'Algorithm', fi: 'Algoritmi' },
						text: {
							en: 'The priority queue invariant is maintained.',
							fi: 'Prioriteettijonon invariantti säilyy.'
						}
					},
					{
						id: phraseIds.emptyGraph,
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
				id: categoryIds.quality,
				title: { en: 'Code quality', fi: 'Koodin laatu' },
				maxPoints: 4,
				gradeScale: null,
				phrases: [
					{
						id: phraseIds.clearNames,
						points: null,
						tone: 'note',
						text: { en: 'Names communicate intent clearly.', fi: 'Nimet kuvaavat tarkoitusta.' }
					}
				]
			}
		]
	};

	const scaleRubric: Rubric = {
		title: 'Graph algorithms (scale)',
		type: 'scale',
		aggregation: 'average',
		outputMaxPoints: 5,
		categories: [
			{
				id: categoryIds.quality,
				title: { en: 'Code quality', fi: 'Koodin laatu' },
				maxPoints: 0,
				gradeScale: { max: 5, step: 1 },
				phrases: []
			}
		]
	};

	const matrixRubric: Rubric = {
		title: 'Graph algorithms (matrix)',
		type: 'matrix',
		aggregation: 'sum',
		columns: levelColumns,
		categories: [structure]
	};

	const rubric: Rubric =
		selectedSurface === 'applied' && showsLevels
			? matrixRubric
			: selectedSurface === 'applied' &&
				  (selectedVariant === 'grade-scale' || selectedVariant === 'grade-scale-unrated')
				? scaleRubric
				: pointsRubric;

	const annotation = newAnnotation(
		{ startLine: 2, startColumn: 5, endLine: 3, endColumn: 20 },
		{
			id: 'EmptyGraph01',
			contentHtml: '<p>The empty graph case returns before initializing the queue.</p>',
			categoryId: categoryIds.correctness,
			phraseId: phraseIds.emptyGraph,
			tone: 'improve'
		}
	);
	const review = new ReviewState({
		courseId: 7,
		studentId: '42',
		lang: 'en',
		documentId: 'review-1',
		document: doc({ fileAnnotations: { [helloBest]: [annotation] } }),
		loadFiles: async () => [],
		saveDocument: async () => ({ success: true, documentId: 'review-1' })
	});
	const astate = new AssessmentState({
		courseId: 7,
		exerciseId: 101,
		studentId: 42,
		submissionId: 5002,
		memberIds: selectedVariant === 'group' ? [42, 43] : [42],
		rubric,
		initialFeedbackLanguage: 'en',
		feedbackLanguages: ['en'],
		review,
		save: async () => ({
			success: true,
			revision: '00000000-0000-4000-8000-000000000001'
		})
	});
	astate.seed(null, selectedVariant === 'locked');
	if (rubric === pointsRubric) {
		astate.selections[categoryIds.correctness] = {
			items:
				selectedVariant === 'empty'
					? []
					: [
							{
								id: appliedItemId,
								phraseId: phraseIds.priorityInvariant,
								tone: 'good',
								content: '<p>The priority queue invariant is maintained.</p>'
							}
						],
			pointsOverride: selectedVariant === 'empty' ? null : 5,
			comment: selectedVariant === 'empty' ? '' : '<p>Strong overall solution.</p>',
			grade: null
		};
		astate.selections[categoryIds.quality] = {
			items: [],
			pointsOverride: rated ? 4 : null,
			comment: '',
			grade: null
		};
	} else if (rubric === scaleRubric) {
		astate.selections[categoryIds.quality] = {
			items: [],
			pointsOverride: null,
			comment: '',
			grade: rated ? 4 : null
		};
	} else {
		astate.selections[categoryIds.structure] = {
			items: [],
			pointsOverride: null,
			comment: '<p>The queue interface made the traversal easy to follow.</p>',
			grade: null,
			ratingId: levelIds.meets,
			rating: null
		};
	}
	const appliedCategory = rubric.categories[0];
	astate.generalFeedback = '<p>Your implementation is clear and nearly complete.</p>';
	astate.staffNotes = 'Check the resubmission before publishing.';
	if (
		selectedVariant === 'sent' ||
		selectedVariant === 'reconciliation-warning' ||
		selectedVariant === 'readonly'
	)
		astate.status = 'SENT';
	if (selectedVariant === 'conflict' || selectedVariant === 'sending-conflict') {
		astate.saveState = 'conflict';
		astate.conflictReason = selectedVariant === 'sending-conflict' ? 'sending' : 'stale-assessment';
	}
	if (selectedVariant === 'feedback-too-large') {
		astate.saveState = 'error';
		astate.saveFailure = 'feedback-too-large';
	}

	const controller = new ApplyController({ review, astate, cardApi: () => undefined });
	if (selectedVariant === 'pending') {
		controller.pending = {
			category: rubric.categories[0],
			phrase: rubric.categories[0].phrases[1],
			lang: 'en'
		};
	}

	onDestroy(() => review.dispose());
</script>

{#if surface === 'finalize'}
	<div
		class="w-[34rem] max-w-[94vw] rounded-xl border border-surface-300-700 bg-surface-50-950 p-5"
	>
		<FinalizePanel
			{astate}
			{rubric}
			lang="en"
			isTeacher
			preview={selectedVariant === 'error'
				? null
				: {
						html: serverSanitizedHtml(
							'<div><p><strong>Assessment preview</strong></p><p>Your implementation is clear and nearly complete.</p></div>'
						),
						points: astate.points ?? 0
					}}
			previewState={selectedVariant === 'loading'
				? 'loading'
				: selectedVariant === 'error'
					? 'error'
					: 'idle'}
			sending={selectedVariant === 'loading'}
			sendError={selectedVariant === 'error'
				? 'The assessment could not be sent.'
				: selectedVariant === 'save-error'
					? 'Couldn’t save your changes. Try saving again before sending.'
					: null}
			sendWarning={selectedVariant === 'reconciliation-warning'
				? 'The grade reached A+, but the assessment needs reconciliation in Hanami.'
				: null}
			saveBeforeSendFailed={selectedVariant === 'save-error'}
			onGoToStep={() => undefined}
			onSend={() => undefined}
			onRetrySave={() => undefined}
		/>
	</div>
{:else if surface === 'phrase-bank'}
	<div class="w-96 max-w-[94vw] rounded-xl border border-surface-300-700 bg-surface-50-950">
		<PhraseBank
			category={rubric.categories[0]}
			rubricType={rubric.type}
			{controller}
			lang="en"
			languages={['en', 'fi']}
			readonly={selectedVariant === 'readonly'}
			onLanguageChange={() => undefined}
			onApplied={() => undefined}
		/>
	</div>
{:else}
	<div
		class="w-[34rem] max-w-[94vw] rounded-xl border border-surface-300-700 bg-surface-50-950 p-5"
	>
		<AppliedPanel
			category={appliedCategory}
			{rubric}
			columns={rubric.columns ?? []}
			{astate}
			{controller}
			lang="en"
			justAppliedId={selectedVariant === 'default' ? appliedItemId : null}
			onJumpToAnnotation={() => undefined}
		/>
	</div>
{/if}
