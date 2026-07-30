<script lang="ts">
	import ChevronDownIcon from '@lucide/svelte/icons/chevron-down';
	import PlusIcon from '@lucide/svelte/icons/plus';
	import Trash2Icon from '@lucide/svelte/icons/trash-2';
	import { Collapsible, useCollapsible } from '@skeletonlabs/skeleton-svelte';
	import type { HTMLAttributes } from 'svelte/elements';
	import FormField from '$lib/components/FormField.svelte';
	import ReorderButtons from '$lib/components/ReorderButtons.svelte';
	import { m } from '$lib/paraglide/messages';
	import { getLocale } from '$lib/paraglide/runtime';
	import type { Rubric, RubricCategory } from '$lib/grading/rubric-model';
	import { languageName } from '$lib/utils/language';
	import { categoryMax, localized } from '$lib/grading/rubric';
	import { cn } from '$lib/utils/tailwind';
	import RubricPhraseEditor from './RubricPhraseEditor.svelte';
	import { categoryMaxPointsInvalid, gradeScaleErrors, matchingPhrases } from './rubric-editor';
	import { RUBRIC_LIMITS } from '$lib/grading/rubric-limits';
	import { MAX_GRADING_POINTS } from '$lib/http/points-contract';

	let {
		rubric,
		category = $bindable(),
		index,
		count,
		expanded,
		query,
		language,
		isTeacher,
		titleError = false,
		phraseTextErrors = new Set<string>(),
		ontoggle,
		onmoveup,
		onmovedown,
		onremove,
		onaddphrase,
		onmovephrase,
		onremovephrase
	}: {
		rubric: Rubric;
		category: RubricCategory;
		index: number;
		count: number;
		expanded: boolean;
		query: string;
		language: string;
		isTeacher: boolean;
		titleError?: boolean;
		phraseTextErrors?: Set<string>;
		ontoggle: (open: boolean) => void;
		onmoveup: () => void;
		onmovedown: () => void;
		onremove: () => void;
		onaddphrase: () => void;
		onmovephrase: (index: number, offset: -1 | 1) => void;
		onremovephrase: (index: number) => void;
	} = $props();

	const filteredPhrases = $derived(matchingPhrases(category, query));
	const querying = $derived(query.trim().length > 0);
	const phraseSummary = $derived(
		querying
			? m.rubrics_phrase_matches({
					visible: filteredPhrases.length,
					total: category.phrases.length
				})
			: m.rubrics_phrase_count({ count: category.phrases.length })
	);
	const inputClass = 'input bg-surface-50-950 px-3 py-2 disabled:opacity-50';
	const locale = getLocale();
	const scaleErrors = $derived(gradeScaleErrors(category.gradeScale));
	const scaleMaxErrorId = $derived(
		scaleErrors.max ? `category-${category.id}-scale-max-error` : undefined
	);
	const scaleStepErrorId = $derived(
		scaleErrors.step ? `category-${category.id}-scale-step-error` : undefined
	);
	const maxPointsError = $derived(categoryMaxPointsInvalid(rubric, category));

	const collapsible = useCollapsible(() => ({
		id: `rubric-category-${category.id}`,
		open: expanded,
		onOpenChange: ({ open }) => {
			if (open !== expanded) ontoggle(open);
		}
	}));

	function setGradeScale(key: 'max' | 'step', raw: string) {
		const value = raw === '' ? 0 : Math.round(Number(raw) || 0);
		category.gradeScale = { max: 0, step: 0, ...category.gradeScale, [key]: value };
	}

	function setMaxPoints(raw: string) {
		category.maxPoints = raw === '' ? 0 : Math.round(Number(raw) || 0);
	}

	function removeCategory(trigger: HTMLButtonElement) {
		const section = trigger.closest<HTMLElement>('[data-category-id]');
		const sections = [...document.querySelectorAll<HTMLElement>('[data-category-id]')];
		const currentIndex = section ? sections.indexOf(section) : -1;
		const adjacent = sections[currentIndex + 1] ?? sections[currentIndex - 1];
		const focusTarget =
			adjacent?.querySelector<HTMLButtonElement>('[data-rubric-category-trigger]') ??
			document.querySelector<HTMLButtonElement>('[data-rubric-add-category]');
		onremove();
		queueMicrotask(() => {
			if (focusTarget?.isConnected) focusTarget.focus();
		});
	}
</script>

<Collapsible.Provider value={collapsible}>
	{#snippet element(rootAttrs)}
		<section
			{...rootAttrs as HTMLAttributes<HTMLElement>}
			id={`category-${category.id}`}
			data-category-id={category.id}
			class="scroll-mt-52 items-stretch! gap-0! overflow-hidden rounded-xl border border-surface-300-700 bg-surface-50-950"
		>
			<div
				class={cn(
					'flex min-w-0 items-center gap-1 border-b-surface-300-700 bg-surface-100/70 p-2 dark:bg-surface-900/50',
					expanded && 'border-b'
				)}
			>
				<Collapsible.Trigger>
					{#snippet element(triggerAttrs)}
						<button
							{...triggerAttrs}
							type="button"
							data-rubric-category-trigger
							class="flex min-w-0 grow items-center gap-3 rounded-lg px-2 py-1.5 text-left hover:bg-surface-200/70 dark:hover:bg-surface-800"
						>
							<ChevronDownIcon
								class={cn(
									'size-4 shrink-0 text-surface-600 transition-transform',
									!expanded && '-rotate-90'
								)}
								aria-hidden="true"
							/>
							<span class="min-w-0 grow">
								<span class="block truncate text-sm font-semibold dark:text-surface-100">
									{localized(category.title, language) || m.rubrics_untitled()}
								</span>
								<span class="block text-xs text-surface-600-400">
									{phraseSummary} · {m.rubrics_max_total({ points: categoryMax(category) })}
								</span>
							</span>
						</button>
					{/snippet}
				</Collapsible.Trigger>
				{#if isTeacher}
					<ReorderButtons
						moveUpLabel={m.rubrics_move_category_up()}
						moveDownLabel={m.rubrics_move_category_down()}
						disableUp={querying || index === 0}
						disableDown={querying || index === count - 1}
						{onmoveup}
						{onmovedown}
					/>
					<button
						type="button"
						onclick={(event) => removeCategory(event.currentTarget)}
						disabled={count <= 1}
						aria-label={m.rubrics_remove_category()}
						title={m.rubrics_remove_category()}
						class="touch-target btn-icon shrink-0 preset-tonal-error btn-icon-sm disabled:pointer-events-none disabled:opacity-35"
					>
						<Trash2Icon class="size-4" aria-hidden="true" />
					</button>
				{/if}
			</div>

			<Collapsible.Content>
				{#if expanded}
					<div class="space-y-6 p-3 sm:p-4">
						<FormField
							id={`category-${category.id}-title`}
							label={m.rubrics_category_title_language({
								language: languageName(language, locale)
							})}
							error={titleError ? m.rubrics_validation_localized_required() : undefined}
							class="max-w-md"
						>
							{#snippet children({ id, describedBy })}
								<input
									{id}
									type="text"
									maxlength={RUBRIC_LIMITS.localizedValueChars}
									bind:value={category.title[language]}
									aria-invalid={titleError ? 'true' : undefined}
									aria-describedby={describedBy}
									disabled={!isTeacher}
									class={inputClass}
								/>
							{/snippet}
						</FormField>
						{#if rubric.type === 'scale'}
							<fieldset class="max-w-xs">
								<legend class="mb-1 block text-xs font-medium text-surface-700-300">
									{m.rubrics_grade_scale()}
								</legend>
								<div class="grid grid-cols-2 gap-2">
									<input
										type="number"
										min="1"
										value={category.gradeScale?.max || ''}
										oninput={(event) => setGradeScale('max', event.currentTarget.value)}
										disabled={!isTeacher}
										aria-label={m.rubrics_grade_scale_max()}
										aria-invalid={scaleErrors.max ? 'true' : undefined}
										aria-describedby={scaleMaxErrorId}
										placeholder={m.rubrics_grade_scale_max()}
										class={inputClass}
									/>
									<input
										type="number"
										min="1"
										value={category.gradeScale?.step || ''}
										oninput={(event) => setGradeScale('step', event.currentTarget.value)}
										disabled={!isTeacher}
										aria-label={m.rubrics_grade_scale_step()}
										aria-invalid={scaleErrors.step ? 'true' : undefined}
										aria-describedby={scaleStepErrorId}
										placeholder={m.rubrics_grade_scale_step()}
										class={inputClass}
									/>
								</div>
								{#if scaleErrors.max}
									<p
										id={scaleMaxErrorId}
										class="mt-1 text-xs text-error-700 dark:text-error-400"
										role="alert"
									>
										{m.rubrics_validation_grade_scale_max()}
									</p>
								{/if}
								{#if scaleErrors.step}
									<p
										id={scaleStepErrorId}
										class="mt-1 text-xs text-error-700 dark:text-error-400"
										role="alert"
									>
										{m.rubrics_validation_grade_scale_step()}
									</p>
								{/if}
							</fieldset>
						{:else}
							<FormField
								id={`category-${category.id}-max-points`}
								label={m.rubrics_max_points()}
								error={maxPointsError
									? m.rubrics_validation_max_points({ max: MAX_GRADING_POINTS })
									: undefined}
								class="max-w-40"
							>
								{#snippet children({ id, describedBy })}
									<input
										{id}
										type="number"
										min="1"
										value={category.maxPoints || ''}
										oninput={(event) => setMaxPoints(event.currentTarget.value)}
										aria-invalid={maxPointsError ? 'true' : undefined}
										aria-describedby={describedBy}
										disabled={!isTeacher}
										class={inputClass}
									/>
								{/snippet}
							</FormField>
						{/if}

						<section class="space-y-3">
							<div class="flex items-center justify-between gap-3">
								<h3 class="text-sm font-semibold text-surface-800-200">
									{m.rubrics_phrases()}
								</h3>
								{#if isTeacher}
									<button
										type="button"
										onclick={onaddphrase}
										data-rubric-add-phrase
										class="touch-target btn preset-tonal btn-sm"
									>
										<PlusIcon class="size-4" aria-hidden="true" />
										{m.rubrics_add_phrase()}
									</button>
								{/if}
							</div>
							{#if category.phrases.length === 0}
								<p
									class="rounded-lg border border-dashed border-surface-300-700 p-4 text-sm text-surface-600"
								>
									{m.rubrics_no_phrases()}
								</p>
							{:else if filteredPhrases.length === 0}
								<p
									class="rounded-lg border border-dashed border-surface-300-700 p-4 text-sm text-surface-600"
								>
									{m.rubrics_no_matching_phrases()}
								</p>
							{/if}
							<div class="space-y-3">
								{#each filteredPhrases as phrase (phrase.id)}
									{@const phraseIndex = category.phrases.findIndex(
										(candidate) => candidate.id === phrase.id
									)}
									<RubricPhraseEditor
										bind:phrase={category.phrases[phraseIndex]}
										index={phraseIndex}
										count={category.phrases.length}
										{language}
										reorderingDisabled={querying}
										pointsEnabled={rubric.type === 'points'}
										textError={phraseTextErrors.has(phrase.id)}
										{isTeacher}
										onmoveup={() => onmovephrase(phraseIndex, -1)}
										onmovedown={() => onmovephrase(phraseIndex, 1)}
										onremove={() => onremovephrase(phraseIndex)}
									/>
								{/each}
							</div>
						</section>
					</div>
				{/if}
			</Collapsible.Content>
		</section>
	{/snippet}
</Collapsible.Provider>
