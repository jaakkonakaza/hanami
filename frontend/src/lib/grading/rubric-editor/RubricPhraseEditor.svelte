<script lang="ts">
	import Trash2Icon from '@lucide/svelte/icons/trash-2';
	import LabeledTextarea from '$lib/components/LabeledTextarea.svelte';
	import ReorderButtons from '$lib/components/ReorderButtons.svelte';
	import { m } from '$lib/paraglide/messages';
	import { getLocale } from '$lib/paraglide/runtime';
	import type { PhraseTone } from '$lib/annotations/models';
	import type { RubricPhrase } from '$lib/grading/rubric-model';
	import { languageName } from '$lib/utils/language';
	import { parseOptionalInteger } from '$lib/utils/number';
	import { RUBRIC_LIMITS } from '$lib/grading/rubric-limits';
	import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
	import { phrasePointsInvalid } from './rubric-editor';

	let {
		phrase = $bindable(),
		index,
		count,
		language,
		reorderingDisabled,
		pointsEnabled = true,
		textError = false,
		isTeacher,
		onmoveup,
		onmovedown,
		onremove
	}: {
		phrase: RubricPhrase;
		index: number;
		count: number;
		language: string;
		reorderingDisabled: boolean;
		pointsEnabled?: boolean;
		textError?: boolean;
		isTeacher: boolean;
		onmoveup: () => void;
		onmovedown: () => void;
		onremove: () => void;
	} = $props();

	const tones: { value: PhraseTone; label: () => string }[] = [
		{ value: 'good', label: m.rubrics_tone_good },
		{ value: 'note', label: m.rubrics_tone_note },
		{ value: 'improve', label: m.rubrics_tone_improve }
	];

	const inputClass = 'input bg-surface-50-950 px-3 py-2 disabled:opacity-50';
	const locale = getLocale();
	const pointsError = $derived(phrasePointsInvalid(phrase.points));
	const pointsErrorId = $derived(pointsError ? `phrase-${phrase.id}-points-error` : undefined);

	function setPoints(raw: string) {
		phrase.points = parseOptionalInteger(raw);
	}

	function removePhrase(trigger: HTMLButtonElement) {
		const article = trigger.closest<HTMLElement>('[data-phrase-id]');
		const category = trigger.closest<HTMLElement>('[data-category-id]');
		const phrases = [...(category?.querySelectorAll<HTMLElement>('[data-phrase-id]') ?? [])];
		const currentIndex = article ? phrases.indexOf(article) : -1;
		const adjacent = phrases[currentIndex + 1] ?? phrases[currentIndex - 1];
		const focusTarget =
			adjacent?.querySelector<HTMLTextAreaElement>('textarea') ??
			category?.querySelector<HTMLButtonElement>('[data-rubric-add-phrase]');
		onremove();
		queueMicrotask(() => {
			if (focusTarget?.isConnected) focusTarget.focus();
		});
	}
</script>

<article data-phrase-id={phrase.id} class="space-y-3 rounded-xl border border-surface-300-700 p-3">
	<div class="flex min-w-0 items-center justify-between gap-3">
		<h4 class="truncate text-sm font-semibold text-surface-800-200">
			{m.rubrics_phrase_number({ number: index + 1 })}
		</h4>
		{#if isTeacher}
			<div class="flex shrink-0 items-center gap-1">
				<ReorderButtons
					moveUpLabel={m.rubrics_move_phrase_up()}
					moveDownLabel={m.rubrics_move_phrase_down()}
					disableUp={reorderingDisabled || index === 0}
					disableDown={reorderingDisabled || index === count - 1}
					{onmoveup}
					{onmovedown}
				/>
				<button
					type="button"
					onclick={(event) => removePhrase(event.currentTarget)}
					aria-label={m.rubrics_remove_phrase()}
					title={m.rubrics_remove_phrase()}
					class="touch-target btn-icon preset-tonal-error btn-icon-sm"
				>
					<Trash2Icon class="size-4" aria-hidden="true" />
				</button>
			</div>
		{/if}
	</div>

	<div
		class={pointsEnabled
			? 'grid gap-3 sm:grid-cols-[minmax(0,1fr)_8rem] xl:grid-cols-[10rem_7rem]'
			: 'max-w-40'}
	>
		<label class="block min-w-0 space-y-1">
			<span class="block text-xs font-medium text-surface-700-300">
				{m.rubrics_phrase_tone()}
			</span>
			<select bind:value={phrase.tone} disabled={!isTeacher} class={inputClass}>
				{#each tones as tone (tone.value)}
					<option value={tone.value}>{tone.label()}</option>
				{/each}
			</select>
		</label>
		{#if pointsEnabled}
			<div class="min-w-0">
				<label class="block min-w-0 space-y-1">
					<span class="block text-xs font-medium text-surface-700-300">
						{m.rubrics_points_optional()}
					</span>
					<input
						type="number"
						step="1"
						value={phrase.points ?? ''}
						oninput={(event) => setPoints(event.currentTarget.value)}
						aria-invalid={pointsError ? 'true' : undefined}
						aria-describedby={pointsErrorId}
						disabled={!isTeacher}
						placeholder={m.rubrics_points()}
						class={inputClass}
					/>
				</label>
				{#if pointsError}
					<p
						id={pointsErrorId}
						class="mt-1 text-xs text-error-700 dark:text-error-400"
						role="alert"
					>
						{m.rubrics_validation_phrase_points({ max: MAX_GRADING_POINTS })}
					</p>
				{/if}
			</div>
		{/if}
	</div>

	<LabeledTextarea
		label={m.rubrics_phrase_text_language({ language: languageName(language, locale) })}
		bind:value={phrase.text[language]}
		maxlength={RUBRIC_LIMITS.localizedValueChars}
		error={textError ? m.rubrics_validation_localized_required() : undefined}
		disabled={!isTeacher}
	/>

	{#if phrase.group}
		<label class="block min-w-0 space-y-1">
			<span class="block text-xs font-medium text-surface-700-300">
				{m.rubrics_phrase_group_language({ language: languageName(language, locale) })}
			</span>
			<input
				type="text"
				maxlength={RUBRIC_LIMITS.localizedValueChars}
				bind:value={phrase.group[language]}
				disabled={!isTeacher}
				class={inputClass}
			/>
		</label>
	{/if}
</article>
