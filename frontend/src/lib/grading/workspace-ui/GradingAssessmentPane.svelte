<script lang="ts">
	import ChevronLeftIcon from '@lucide/svelte/icons/chevron-left';
	import ChevronRightIcon from '@lucide/svelte/icons/chevron-right';
	import type { SanitizedHtml } from '$lib/html/sanitized-html';
	import type { Rubric } from '$lib/grading/rubric-model';
	import { localized } from '$lib/grading/rubric';
	import { m } from '$lib/paraglide/messages';
	import AppliedPanel from './AppliedPanel.svelte';
	import type { ApplyController } from './apply-controller.svelte';
	import type { AssessmentState } from './assessment-state.svelte';
	import FinalizePanel from './FinalizePanel.svelte';
	import type { GradingStep } from './steps';

	let {
		activeStep,
		step,
		stepCount,
		astate,
		controller,
		rubric,
		lang,
		isTeacher,
		justAppliedId,
		preview,
		previewState,
		sending,
		sendError,
		sendWarning,
		saveBeforeSendFailed,
		editCodeComments = false,
		onJumpToAnnotation,
		onGoToStep,
		onSend,
		onRetrySave
	}: {
		activeStep: GradingStep;
		step: number;
		stepCount: number;
		astate: AssessmentState;
		controller: ApplyController;
		rubric: Rubric;
		lang: string;
		isTeacher: boolean;
		justAppliedId: string | null;
		preview: { html: SanitizedHtml; points: number } | null;
		previewState: 'idle' | 'loading' | 'error';
		sending: boolean;
		sendError: string | null;
		sendWarning: string | null;
		saveBeforeSendFailed: boolean;
		editCodeComments?: boolean;
		onJumpToAnnotation: (fileKey: string, annotationId: string) => void;
		onGoToStep: (step: number) => void;
		onSend: () => void;
		onRetrySave: () => void;
	} = $props();

	const stepTitle = $derived(
		activeStep.kind === 'category' ? localized(activeStep.category.title, lang) : m.pages_finalize()
	);
	const stepNavigationButton =
		'touch-target shrink-0 rounded p-1 text-surface-700-300 hover:preset-tonal disabled:opacity-40';
</script>

<nav
	aria-label={m.pages_rubric_button()}
	class="sticky top-0 z-10 flex shrink-0 items-center gap-1 border-b border-surface-200-800 bg-surface-50-950 px-2 py-1.5"
>
	<button
		type="button"
		onclick={() => onGoToStep(step - 1)}
		disabled={step === 0}
		aria-label={m.pages_prev_step()}
		title={m.pages_prev_step()}
		class={stepNavigationButton}
	>
		<ChevronLeftIcon class="size-4" aria-hidden="true" />
	</button>
	<div class="min-w-0 flex-1 text-center">
		<p class="truncate text-sm font-medium text-surface-950-50">{stepTitle}</p>
		<p class="text-xs text-surface-600-400">{m.pages_step_label({ n: step + 1, m: stepCount })}</p>
	</div>
	<button
		type="button"
		onclick={() => onGoToStep(step + 1)}
		disabled={step >= stepCount - 1}
		aria-label={m.pages_next_step()}
		title={m.pages_next_step()}
		class={stepNavigationButton}
	>
		<ChevronRightIcon class="size-4" aria-hidden="true" />
	</button>
</nav>

<div class="space-y-4 p-4">
	{#if activeStep.kind === 'category'}
		<AppliedPanel
			category={activeStep.category}
			{rubric}
			{astate}
			{controller}
			{lang}
			columns={rubric.columns ?? []}
			{justAppliedId}
			{editCodeComments}
			{onJumpToAnnotation}
		/>
	{:else}
		<FinalizePanel
			{astate}
			{rubric}
			{lang}
			{isTeacher}
			{preview}
			{previewState}
			{sending}
			{sendError}
			{sendWarning}
			{saveBeforeSendFailed}
			{onGoToStep}
			{onSend}
			{onRetrySave}
		/>
	{/if}
</div>
