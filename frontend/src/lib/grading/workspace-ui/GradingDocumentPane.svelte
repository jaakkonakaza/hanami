<script lang="ts">
	import { FEEDBACK_FRAME_SANDBOX } from '$lib/aplus/feedback-frame';
	import SubmissionTags from '$lib/aplus/SubmissionTags.svelte';
	import Alert from '$lib/components/Alert.svelte';
	import type { ExerciseScope, GradingQueueEntry } from '$lib/grading/queue';
	import type { Rubric, RubricCategory } from '$lib/grading/rubric-model';
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import { m } from '$lib/paraglide/messages';
	import type { ApplyController } from './apply-controller.svelte';
	import type { AssessmentState } from './assessment-state.svelte';
	import GradingFileCard from './GradingFileCard.svelte';
	import GradingStepper from './GradingStepper.svelte';
	import GradingWorkspaceSkeleton from './GradingWorkspaceSkeleton.svelte';
	import type { SubmissionMeta } from '$lib/grading/model/submission';
	import type { GradingStep } from './steps';
	import { orderGradingFileViews } from './grading-file-order';
	import { parseFileKey } from '$lib/submissions/model/file-ref';
	import ScrollRegion from '$lib/workspace/ScrollRegion.svelte';

	let {
		steps,
		step,
		done,
		lang,
		onStep,
		entry,
		loadState,
		scope,
		onRetryLoad,
		astate,
		submissionMeta,
		autoFeedbackDocument,
		review,
		rubric,
		controller,
		activeCategory,
		fileCards,
		activeFileKey,
		onFileFocus,
		onSelectPhrase,
		externalCategoryId = null
	}: {
		steps: GradingStep[];
		step: number;
		done: boolean[];
		lang: string;
		onStep: (step: number) => void;
		entry: GradingQueueEntry;
		loadState: 'loading' | 'ready' | 'error';
		scope: ExerciseScope;
		onRetryLoad: () => void;
		astate: AssessmentState;
		submissionMeta: SubmissionMeta | null;
		autoFeedbackDocument: string | null;
		review: ReviewState;
		rubric: Rubric;
		controller: ApplyController;
		activeCategory: RubricCategory | null;
		fileCards: Record<string, GradingFileCard | undefined>;
		activeFileKey?: string;
		onFileFocus: (fileKey: string) => void;
		onSelectPhrase: () => void;
		externalCategoryId?: string | null;
	} = $props();

	const orderedFileViews = $derived(orderGradingFileViews(review.visibleOpenFileViews));
</script>

<div class="flex h-full min-h-0 flex-col">
	<GradingStepper {steps} active={step} {done} {lang} {onStep} />
	<ScrollRegion class="overscroll-y-contain">
		<section class="flex min-h-full flex-col gap-4 p-4 md:p-6">
			{#if entry.submissionTags.length > 0}
				<div class="rounded-xl border border-surface-300-700 p-4">
					<SubmissionTags tags={entry.submissionTags} />
				</div>
			{/if}

			{#if loadState === 'loading'}
				<GradingWorkspaceSkeleton filenames={scope.submittableFileNames} />
			{:else if loadState === 'error'}
				<div class="flex grow flex-col items-center justify-center gap-2 text-sm">
					<p class="text-error-700 dark:text-error-400">{m.pages_load_error()}</p>
					<button
						type="button"
						onclick={onRetryLoad}
						class="btn preset-outlined-surface-300-700 btn-sm"
					>
						{m.composer_retry()}
					</button>
				</div>
			{:else}
				{#if astate.lockedByOtherGrader}<Alert tone="warning">{m.grading_locked_by_other()}</Alert
					>{/if}
				{#if submissionMeta && entry.gradingMode === 'AUTOMATIC'}
					<details class="rounded-xl border border-surface-300-700 p-4">
						<summary class="cursor-pointer text-sm font-medium dark:text-surface-200">
							{m.grading_queue_autograder({
								grade: submissionMeta.grade,
								max: submissionMeta.maxPoints
							})}
						</summary>
						{#if autoFeedbackDocument}
							<iframe
								title={m.grading_auto_feedback_frame_title()}
								sandbox={FEEDBACK_FRAME_SANDBOX}
								referrerpolicy="no-referrer"
								srcdoc={autoFeedbackDocument}
								class="mt-3 min-h-48 w-full rounded-lg border border-surface-300-700 bg-white"
							></iframe>
						{:else}
							<p class="mt-3 text-sm text-surface-600-400">{m.grading_queue_no_auto_feedback()}</p>
						{/if}
					</details>
				{:else if !submissionMeta}
					<p class="rounded-xl border border-surface-300-700 p-4 text-sm text-surface-600-400">
						{m.grading_queue_no_submission()}
					</p>
				{/if}
				{#each orderedFileViews as view (view.key)}
					<div onfocusin={() => onFileFocus(view.key)}>
						<GradingFileCard
							bind:this={fileCards[view.key]}
							{review}
							{view}
							{rubric}
							{lang}
							readonly={astate.readonly}
							showPoints={astate.status === 'SENT'}
							activeCategoryId={activeCategory?.id ?? null}
							onSelectionChange={(selection) => controller.reportSelection(view.key, selection)}
							{onSelectPhrase}
							{externalCategoryId}
							loadImmediately={view.key === activeFileKey}
							onShow={() => void review.loadFile(parseFileKey(view.key))}
						/>
					</div>
				{/each}
			{/if}
		</section>
	</ScrollRegion>
</div>
