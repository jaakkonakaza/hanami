<script lang="ts">
	import CheckIcon from '@lucide/svelte/icons/check';
	import Loader from '@lucide/svelte/icons/loader';
	import SendIcon from '@lucide/svelte/icons/send';
	import TriangleAlertIcon from '@lucide/svelte/icons/triangle-alert';
	import type { Rubric } from '$lib/grading/rubric-model';
	import { categoryScoreLabel, localized } from '$lib/grading/rubric';
	import { btnPrimary, cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';
	import type { AssessmentState } from './assessment-state.svelte';
	import CategoryStatusIcon from './CategoryStatusIcon.svelte';
	import LabeledTextarea from '$lib/components/LabeledTextarea.svelte';
	import RichTextField from './RichTextField.svelte';
	import { categoryDone, gradeTotalMax } from './steps';
	import FormField from '$lib/components/FormField.svelte';
	import Alert from '$lib/components/Alert.svelte';
	import SanitizedHtml from '$lib/html/SanitizedHtml.svelte';
	import type { SanitizedHtml as SanitizedHtmlValue } from '$lib/html/sanitized-html';
	import { formatNumber, parseOptionalPoints } from '$lib/utils/number';
	import { assessmentFeedbackCalculation } from '$lib/grading/assessment-feedback';
	import { getLocale } from '$lib/paraglide/runtime';

	let {
		astate,
		rubric,
		lang,
		isTeacher,
		preview,
		previewState,
		sending,
		sendError,
		sendWarning,
		saveBeforeSendFailed,
		onGoToStep,
		onSend,
		onRetrySave
	}: {
		astate: AssessmentState;
		rubric: Rubric;
		lang: string;
		isTeacher: boolean;
		preview: { html: SanitizedHtmlValue; points: number } | null;
		previewState: 'idle' | 'loading' | 'error';
		sending: boolean;
		sendError: string | null;
		sendWarning: string | null;
		saveBeforeSendFailed: boolean;
		onGoToStep: (index: number) => void;
		onSend: () => void;
		onRetrySave: () => void;
	} = $props();

	const gradeMax = $derived(gradeTotalMax(rubric));
	const conflicted = $derived(astate.saveState === 'conflict');
	const categoryScore = $derived(astate.categoryScore);
	const categoryTotal = $derived(categoryScore.total);
	const calculation = $derived.by(() => {
		const score = astate.score;
		return assessmentFeedbackCalculation(
			rubric,
			getLocale(),
			gradeMax,
			score.total ?? undefined,
			score.overridden,
			score.unroundedTotal ?? score.total ?? undefined
		);
	});
</script>

<div class="space-y-5">
	<section class="space-y-1.5">
		<FormField
			id="final-grade"
			label={m.pages_final_grade()}
			hint={`${categoryTotal === null ? m.grading_category_unrated() : m.pages_final_grade_sum({ points: categoryTotal, max: gradeMax })} · ${m.pages_final_grade_override_hint()}`}
		>
			{#snippet children({ id, describedBy })}
				<span class="flex items-baseline gap-2">
					<input
						{id}
						aria-describedby={describedBy}
						type="number"
						min="0"
						max={gradeMax}
						step="1"
						value={astate.finalGrade ?? ''}
						oninput={(e) =>
							(astate.finalGrade = parseOptionalPoints(e.currentTarget.value, gradeMax))}
						disabled={astate.readonly}
						placeholder={categoryTotal === null ? '' : String(categoryTotal)}
						class="input w-24 bg-surface-50-950 px-3 py-2 text-sm"
					/>
					<span class="text-sm font-semibold dark:text-surface-100">
						{astate.points === null
							? m.grading_category_unrated()
							: `${formatNumber(astate.points)}/${formatNumber(gradeMax)}`}
					</span>
				</span>
			{/snippet}
		</FormField>
	</section>

	<p class="text-xs text-surface-600-400">{calculation}</p>

	{#if !astate.complete}
		<Alert tone="warning">
			{m.grading_incomplete_categories({ count: astate.incompleteCategoryCount })}
		</Alert>
	{/if}
	{#if astate.saveFailure === 'feedback-too-large'}
		<Alert tone="error">{m.grading_feedback_too_large()}</Alert>
	{/if}

	<section class="space-y-1">
		<h3 class="text-sm font-medium dark:text-surface-200">{m.pages_category_summary()}</h3>
		<ul class="space-y-0.5">
			{#each rubric.categories as category, index (category.id)}
				{@const selection = astate.selections[category.id]}
				{@const done = categoryDone(rubric, category, selection, astate.fileAnnotations)}
				{@const score = categoryScoreLabel(rubric, category, selection, astate.fileAnnotations)}
				<li>
					<button
						type="button"
						onclick={() => onGoToStep(index)}
						class="flex w-full items-center gap-2 rounded-lg px-2 py-1.5 text-left text-sm hover:bg-surface-100 dark:hover:bg-surface-800"
					>
						<CategoryStatusIcon {done} size="size-3.5" />
						<span class="min-w-0 grow truncate dark:text-surface-200">
							{localized(category.title, lang)}
						</span>
						<span class="shrink-0 font-display text-xs text-surface-600-400">
							{typeof score.value === 'number'
								? formatNumber(score.value)
								: score.value}/{formatNumber(score.max)}
						</span>
					</button>
				</li>
			{/each}
		</ul>
	</section>

	{#if astate.memberIds.length > 1}
		<p
			class="rounded-lg bg-primary-100 p-2 text-xs text-primary-950 dark:bg-primary-950 dark:text-surface-50"
		>
			{m.grading_queue_group_notice({ ids: astate.memberIds.join(', ') })}
		</p>
	{/if}

	<RichTextField
		id="general-feedback"
		label={m.grading_queue_general_feedback()}
		bind:value={astate.generalFeedback}
		disabled={astate.readonly}
	/>

	<LabeledTextarea
		label={m.grading_queue_staff_notes()}
		bind:value={astate.staffNotes}
		rows={2}
		disabled={astate.readonly}
	/>

	<section class="space-y-1" aria-live="polite" aria-busy={previewState === 'loading'}>
		<h3 class="flex items-center gap-2 text-sm font-medium dark:text-surface-200">
			{m.pages_preview_title()}
			{#if previewState === 'loading'}
				<Loader class="size-3.5 animate-spin text-surface-500" aria-hidden="true" />
			{/if}
		</h3>
		{#if previewState === 'error'}
			<p class="text-xs text-error-700 dark:text-error-400">{m.pages_preview_error()}</p>
		{:else if preview === null}
			<p class="text-xs text-surface-600-400">{m.pages_preview_empty()}</p>
		{:else}
			<div
				class="w-full max-w-none overflow-x-auto overflow-y-hidden bg-surface-50-950 text-surface-900-100"
			>
				<SanitizedHtml html={preview.html} />
			</div>
		{/if}
	</section>

	{#if sendError}
		<div class="flex flex-wrap items-center gap-2">
			<p class="text-sm text-error-700 dark:text-error-400" role="alert">{sendError}</p>
			{#if saveBeforeSendFailed}
				<button
					type="button"
					onclick={onRetrySave}
					disabled={astate.saveState === 'saving' || conflicted}
					class="btn preset-tonal btn-sm"
				>
					{#if astate.saveState === 'saving'}
						<Loader class="size-3.5 animate-spin" aria-hidden="true" />
					{/if}
					{m.composer_retry()}
				</button>
			{/if}
		</div>
	{/if}
	{#if sendWarning}
		<Alert tone="warning">{sendWarning}</Alert>
	{/if}

	{#if astate.status === 'SENT'}
		<p class="flex items-center gap-1.5 text-sm text-success-900 dark:text-success-300">
			<CheckIcon class="size-4" aria-hidden="true" />
			{m.grading_queue_sent_notice()}
		</p>
	{:else if astate.lockedByOtherGrader}
		<p class="flex items-center gap-1.5 text-sm text-warning-950 dark:text-warning-300">
			<TriangleAlertIcon class="size-4 shrink-0" aria-hidden="true" />
			{m.grading_locked_by_other()}
		</p>
	{:else}
		<div class="flex flex-wrap gap-2">
			<button
				type="button"
				onclick={() => void astate.save('DRAFT')}
				disabled={astate.saveState === 'saving' || conflicted}
				class="btn flex-1 preset-tonal btn-sm"
			>
				{m.grading_queue_save_draft()}
			</button>
			<button
				type="button"
				onclick={() => void astate.save('READY')}
				disabled={astate.saveState === 'saving' || conflicted || !astate.complete}
				class="btn flex-1 preset-tonal btn-sm"
			>
				{m.grading_queue_mark_ready()}
			</button>
			{#if isTeacher}
				<button
					type="button"
					onclick={onSend}
					disabled={sending || !astate.complete || !astate.canPublish}
					class={cn(btnPrimary, 'flex-1 btn-sm')}
				>
					{#if sending}
						<Loader class="size-3.5 animate-spin" aria-hidden="true" />
						{m.email_sending()}
					{:else}
						<SendIcon class="size-3.5" aria-hidden="true" />
						{m.grading_queue_send()}
					{/if}
				</button>
			{/if}
		</div>
	{/if}
</div>
