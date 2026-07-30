<script lang="ts">
	import ChevronDownIcon from '@lucide/svelte/icons/chevron-down';
	import PlusIcon from '@lucide/svelte/icons/plus';
	import Trash2Icon from '@lucide/svelte/icons/trash-2';
	import ArrowLeftIcon from '@lucide/svelte/icons/arrow-left';
	import ArrowRightIcon from '@lucide/svelte/icons/arrow-right';
	import { tick } from 'svelte';
	import { SvelteSet } from 'svelte/reactivity';
	import ReorderButtons from '$lib/components/ReorderButtons.svelte';
	import type {
		Rubric,
		RubricCategory,
		RubricColumn,
		RubricLevel
	} from '$lib/grading/rubric-model';
	import { levelPoints, localized } from '$lib/grading/rubric';
	import { m } from '$lib/paraglide/messages';
	import { formatNumber } from '$lib/utils/number';
	import { RUBRIC_LIMITS } from '$lib/grading/rubric-limits';
	import { cn } from '$lib/utils/tailwind';
	import { getViewport } from '$lib/workspace/viewport.svelte';
	import RubricPhraseEditor from './RubricPhraseEditor.svelte';
	import type { RubricEditorValidation } from './rubric-editor';

	let {
		rubric,
		language,
		isTeacher,
		validation,
		onaddcolumn,
		onremovecolumn,
		onmovecolumn,
		onaddcategory,
		onremovecategory,
		onmovecategory,
		onaddphrase,
		onmovephrase,
		onremovephrase
	}: {
		rubric: Rubric;
		language: string;
		isTeacher: boolean;
		validation: RubricEditorValidation;
		onaddcolumn: () => void;
		onremovecolumn: (columnId: string) => void;
		onmovecolumn: (index: number, offset: -1 | 1) => void;
		onaddcategory: () => Promise<string>;
		onremovecategory: (index: number) => void;
		onmovecategory: (index: number, offset: -1 | 1) => void;
		onaddphrase: (category: RubricCategory) => Promise<string>;
		onmovephrase: (category: RubricCategory, index: number, offset: -1 | 1) => void;
		onremovephrase: (category: RubricCategory, index: number) => void;
	} = $props();

	const viewport = getViewport();
	const columns = $derived(rubric.columns ?? []);
	const levelsByCategory = $derived(
		new Map(
			rubric.categories.map((category) => [
				category.id,
				new Map((category.levels ?? []).map((level) => [level.columnId, level]))
			])
		)
	);
	const openPhrases = new SvelteSet<string>();

	/**
	 * Read-only fields are `readonly`, never `disabled`: a descriptor taller than the cell scrolls
	 * inside its own box, which only a focusable field lets a keyboard reach.
	 */
	const textInputClass =
		'input bg-surface-50-950 px-2 py-1 text-sm font-semibold read-only:opacity-70';
	const numberInputClass =
		'input bg-surface-50-950 px-2 py-1 text-center font-display text-sm read-only:opacity-70';
	const errorRing = 'ring-1 ring-error-500';

	function levelFor(categoryId: string, columnId: string): RubricLevel | undefined {
		return levelsByCategory.get(categoryId)?.get(columnId);
	}

	function criterionName(category: RubricCategory): string {
		return localized(category.title, language) || m.rubrics_untitled();
	}

	function levelName(column: RubricColumn): string {
		return localized(column.title, language) || m.rubrics_matrix_level_name();
	}

	/**
	 * Svelte skips a DOM write when the value it would set is the one it set last, so a rejected
	 * entry (blank, out of range) has to be echoed back by hand or the field keeps showing a share
	 * the model does not hold.
	 */
	function setFraction(column: RubricColumn, input: HTMLInputElement) {
		const raw = input.value;
		const fraction = Math.min(100, Math.max(0, Math.round(Number(raw) || 0)));
		column.fraction = fraction;
		if (raw === '' || Number(raw) !== fraction) input.value = String(fraction);
	}

	function setMaxPoints(category: RubricCategory, raw: string) {
		category.maxPoints = raw === '' ? 0 : Math.round(Number(raw) || 0);
	}

	function togglePhrases(categoryId: string) {
		if (openPhrases.has(categoryId)) openPhrases.delete(categoryId);
		else openPhrases.add(categoryId);
	}

	function focusFirst(selector: string) {
		document.querySelector<HTMLElement>(selector)?.focus();
	}

	function removeColumn(columnId: string, columnIndex: number) {
		const adjacent = columns[columnIndex + 1] ?? columns[columnIndex - 1];
		onremovecolumn(columnId);
		queueMicrotask(() => {
			focusFirst(
				adjacent
					? `[data-matrix-column-id="${CSS.escape(adjacent.id)}"]`
					: '[data-rubric-add-matrix-column]'
			);
		});
	}

	function removeCategory(categoryIndex: number) {
		const adjacent = rubric.categories[categoryIndex + 1] ?? rubric.categories[categoryIndex - 1];
		onremovecategory(categoryIndex);
		queueMicrotask(() => {
			focusFirst(
				adjacent
					? `[data-criterion-title="${CSS.escape(adjacent.id)}"]`
					: '[data-rubric-add-category]'
			);
		});
	}

	async function addCategory() {
		const id = await onaddcategory();
		await tick();
		focusFirst(`[data-criterion-title="${CSS.escape(id)}"]`);
	}

	async function addPhrase(category: RubricCategory) {
		openPhrases.add(category.id);
		const id = await onaddphrase(category);
		await tick();
		focusFirst(`[data-phrase-id="${CSS.escape(id)}"] textarea`);
	}
</script>

{#snippet levelNameInput(column: RubricColumn)}
	{@const invalid = validation.columnTitles.has(column.id)}
	<input
		type="text"
		data-matrix-column-id={column.id}
		maxlength={RUBRIC_LIMITS.localizedValueChars}
		bind:value={column.title[language]}
		readonly={!isTeacher}
		aria-label={m.rubrics_matrix_level_name()}
		aria-invalid={invalid ? 'true' : undefined}
		aria-describedby={invalid ? `matrix-column-${column.id}-error` : undefined}
		class={cn(textInputClass, invalid && errorRing)}
	/>
	{#if invalid}
		<span id={`matrix-column-${column.id}-error`} class="sr-only">
			{m.rubrics_validation_localized_required()}
		</span>
	{/if}
{/snippet}

{#snippet fractionInput(column: RubricColumn)}
	{@const invalid = validation.columnFractions.has(column.id)}
	<input
		type="number"
		min="0"
		max="100"
		step="1"
		value={column.fraction}
		oninput={(event) => setFraction(column, event.currentTarget)}
		readonly={!isTeacher}
		aria-label={m.rubrics_matrix_fraction()}
		aria-invalid={invalid ? 'true' : undefined}
		class={cn(numberInputClass, 'w-16', invalid && errorRing)}
	/>
	<span class="text-xs text-surface-600-400" aria-hidden="true">%</span>
{/snippet}

{#snippet columnControls(column: RubricColumn, columnIndex: number)}
	<button
		type="button"
		onclick={() => onmovecolumn(columnIndex, -1)}
		disabled={columnIndex === 0}
		aria-label={m.rubrics_matrix_move_column_left()}
		title={m.rubrics_matrix_move_column_left()}
		class="touch-target btn-icon preset-tonal btn-icon-sm disabled:pointer-events-none disabled:opacity-35"
	>
		<ArrowLeftIcon class="size-4" aria-hidden="true" />
	</button>
	<button
		type="button"
		onclick={() => onmovecolumn(columnIndex, 1)}
		disabled={columnIndex === columns.length - 1}
		aria-label={m.rubrics_matrix_move_column_right()}
		title={m.rubrics_matrix_move_column_right()}
		class="touch-target btn-icon preset-tonal btn-icon-sm disabled:pointer-events-none disabled:opacity-35"
	>
		<ArrowRightIcon class="size-4" aria-hidden="true" />
	</button>
	<button
		type="button"
		onclick={() => removeColumn(column.id, columnIndex)}
		disabled={columns.length <= 1}
		aria-label={m.rubrics_matrix_remove_column()}
		title={m.rubrics_matrix_remove_column()}
		class="touch-target btn-icon preset-tonal-error btn-icon-sm disabled:pointer-events-none disabled:opacity-35"
	>
		<Trash2Icon class="size-4" aria-hidden="true" />
	</button>
{/snippet}

{#snippet criterionTitleInput(category: RubricCategory)}
	{@const invalid = validation.categoryTitles.has(category.id)}
	<input
		type="text"
		data-criterion-title={category.id}
		maxlength={RUBRIC_LIMITS.localizedValueChars}
		bind:value={category.title[language]}
		readonly={!isTeacher}
		aria-label={m.rubrics_matrix_criterion_name()}
		aria-invalid={invalid ? 'true' : undefined}
		aria-describedby={invalid ? `matrix-criterion-${category.id}-error` : undefined}
		class={cn(textInputClass, invalid && errorRing)}
	/>
	{#if invalid}
		<span id={`matrix-criterion-${category.id}-error`} class="sr-only">
			{m.rubrics_validation_localized_required()}
		</span>
	{/if}
{/snippet}

{#snippet maxPointsInput(category: RubricCategory)}
	{@const invalid = validation.maxPoints.has(category.id)}
	<label class="flex items-center gap-1.5">
		<span class="text-xs font-medium text-surface-600-400">{m.rubrics_max_points()}</span>
		<input
			type="number"
			min="1"
			step="1"
			value={category.maxPoints || ''}
			oninput={(event) => setMaxPoints(category, event.currentTarget.value)}
			readonly={!isTeacher}
			aria-label={m.rubrics_max_points()}
			aria-invalid={invalid ? 'true' : undefined}
			class={cn(numberInputClass, 'w-20', invalid && errorRing)}
		/>
	</label>
{/snippet}

{#snippet criterionControls(categoryIndex: number)}
	<ReorderButtons
		moveUpLabel={m.rubrics_move_category_up()}
		moveDownLabel={m.rubrics_move_category_down()}
		disableUp={categoryIndex === 0}
		disableDown={categoryIndex === rubric.categories.length - 1}
		onmoveup={() => onmovecategory(categoryIndex, -1)}
		onmovedown={() => onmovecategory(categoryIndex, 1)}
	/>
	<button
		type="button"
		onclick={() => removeCategory(categoryIndex)}
		disabled={rubric.categories.length <= 1}
		aria-label={m.rubrics_remove_category()}
		title={m.rubrics_remove_category()}
		class="touch-target btn-icon shrink-0 preset-tonal-error btn-icon-sm disabled:pointer-events-none disabled:opacity-35"
	>
		<Trash2Icon class="size-4" aria-hidden="true" />
	</button>
{/snippet}

{#snippet phrasesToggle(category: RubricCategory)}
	{@const open = openPhrases.has(category.id)}
	<button
		type="button"
		onclick={() => togglePhrases(category.id)}
		aria-expanded={open}
		aria-controls={`matrix-phrases-${category.id}`}
		aria-label={m.rubrics_matrix_phrases_toggle({ criterion: criterionName(category) })}
		class="flex items-center gap-1.5 rounded-lg px-2 py-1 text-xs text-surface-700-300 hover:bg-surface-200/70 dark:hover:bg-surface-800"
	>
		<ChevronDownIcon
			class={cn('size-3.5 shrink-0 transition-transform', !open && '-rotate-90')}
			aria-hidden="true"
		/>
		{m.rubrics_phrases()}
		<span class="rounded-full bg-surface-200-800 px-1.5 font-display">
			{formatNumber(category.phrases.length)}
		</span>
	</button>
{/snippet}

{#snippet descriptorCell(category: RubricCategory, column: RubricColumn, level: RubricLevel)}
	{@const invalid = validation.levelDescriptors.has(level.id)}
	<div class="flex h-full min-h-0 flex-col gap-1">
		<textarea
			rows="3"
			maxlength={RUBRIC_LIMITS.localizedValueChars}
			bind:value={level.descriptor[language]}
			readonly={!isTeacher}
			placeholder={m.rubrics_matrix_empty_descriptor()}
			aria-label={m.rubrics_matrix_descriptor({
				criterion: criterionName(category),
				level: levelName(column)
			})}
			aria-invalid={invalid ? 'true' : undefined}
			aria-describedby={invalid ? `matrix-level-${level.id}-error` : undefined}
			class={cn(
				'input min-h-20 w-full flex-1 resize-none overflow-auto bg-surface-50-950 px-2 py-1 text-sm leading-snug read-only:opacity-70',
				invalid && errorRing
			)}></textarea>
		{#if invalid}
			<span id={`matrix-level-${level.id}-error`} class="sr-only">
				{m.rubrics_validation_localized_required()}
			</span>
		{/if}
		<span class="mt-auto block font-display text-xs font-semibold text-surface-600-400">
			{#if rubric.aggregation === 'average'}
				{formatNumber(column.fraction)}%
			{:else}
				{formatNumber(levelPoints(rubric, category, level))} / {formatNumber(category.maxPoints)}
			{/if}
		</span>
	</div>
{/snippet}

{#snippet phraseDrawer(category: RubricCategory)}
	<div id={`matrix-phrases-${category.id}`} class="space-y-3 p-3">
		<div class="flex items-center justify-between gap-3">
			<h3 class="text-sm font-semibold text-surface-800-200">{m.rubrics_phrases()}</h3>
			{#if isTeacher}
				<button
					type="button"
					onclick={() => void addPhrase(category)}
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
		{/if}
		<div class="space-y-3">
			{#each category.phrases as phrase, phraseIndex (phrase.id)}
				<RubricPhraseEditor
					bind:phrase={category.phrases[phraseIndex]}
					index={phraseIndex}
					count={category.phrases.length}
					{language}
					reorderingDisabled={false}
					pointsEnabled={false}
					textError={validation.phraseTexts.has(phrase.id)}
					{isTeacher}
					onmoveup={() => onmovephrase(category, phraseIndex, -1)}
					onmovedown={() => onmovephrase(category, phraseIndex, 1)}
					onremove={() => onremovephrase(category, phraseIndex)}
				/>
			{/each}
		</div>
	</div>
{/snippet}

<section class="space-y-4">
	<div class="flex flex-wrap items-start justify-between gap-3">
		<div>
			<h2 class="text-lg font-semibold dark:text-surface-100">{m.rubrics_matrix_title()}</h2>
			<p class="mt-1 text-sm text-surface-700 dark:text-surface-300">
				{m.rubrics_matrix_description()}
			</p>
		</div>
		{#if isTeacher}
			<button
				type="button"
				onclick={onaddcolumn}
				data-rubric-add-matrix-column
				class="btn preset-tonal btn-sm"
			>
				<PlusIcon class="size-4" aria-hidden="true" />
				{m.rubrics_matrix_add_column()}
			</button>
		{/if}
	</div>

	{#if viewport.wide}
		<div class="overflow-x-auto overflow-y-hidden">
			<table
				class="w-full table-fixed border-separate border-spacing-2"
				style:min-width={`${14 + columns.length * 11}rem`}
			>
				<thead>
					<tr>
						<th scope="col" class="w-56 text-left text-xs font-medium text-surface-600-400">
							<span class="sr-only">{m.rubrics_matrix_criteria()}</span>
						</th>
						{#each columns as column, columnIndex (column.id)}
							<th scope="col" class="space-y-1 align-top">
								{@render levelNameInput(column)}
								<div class="flex flex-wrap items-center gap-1">
									{@render fractionInput(column)}
									{#if isTeacher}
										{@render columnControls(column, columnIndex)}
									{/if}
								</div>
							</th>
						{/each}
					</tr>
				</thead>
				<tbody>
					{#each rubric.categories as category, categoryIndex (category.id)}
						<tr data-criterion-row data-category-id={category.id} class="scroll-mt-40">
							<th scope="row" class="space-y-1 text-left align-top">
								{@render criterionTitleInput(category)}
								<div class="flex flex-wrap items-center gap-1">
									{#if rubric.aggregation === 'sum'}
										{@render maxPointsInput(category)}
									{/if}
									{#if isTeacher}
										{@render criterionControls(categoryIndex)}
									{/if}
								</div>
								{@render phrasesToggle(category)}
							</th>
							{#each columns as column (column.id)}
								{@const level = levelFor(category.id, column.id)}
								<td class="h-px align-top">
									{#if level}
										{@render descriptorCell(category, column, level)}
									{/if}
								</td>
							{/each}
						</tr>
						{#if openPhrases.has(category.id)}
							<tr data-category-id={category.id}>
								<td colspan={columns.length + 1} class="rounded-xl bg-surface-100-900 p-0">
									{@render phraseDrawer(category)}
								</td>
							</tr>
						{/if}
					{/each}
				</tbody>
			</table>
		</div>
	{:else}
		<div class="space-y-4">
			<div class="space-y-2 border-b border-surface-300-700 pb-4">
				<h3 class="text-sm font-semibold dark:text-surface-100">
					{m.rubrics_matrix_levels()}
				</h3>
				{#each columns as column, columnIndex (column.id)}
					<div class="space-y-1 border-t border-surface-200-800 pt-2 first:border-t-0 first:pt-0">
						{@render levelNameInput(column)}
						<div class="flex flex-wrap items-center gap-1">
							{@render fractionInput(column)}
							{#if isTeacher}
								{@render columnControls(column, columnIndex)}
							{/if}
						</div>
					</div>
				{/each}
			</div>

			{#each rubric.categories as category, categoryIndex (category.id)}
				<section
					data-category-id={category.id}
					class="scroll-mt-40 space-y-3 rounded-xl border border-surface-300-700 p-3"
				>
					<div class="space-y-1">
						{@render criterionTitleInput(category)}
						<div class="flex flex-wrap items-center gap-1">
							{#if rubric.aggregation === 'sum'}
								{@render maxPointsInput(category)}
							{/if}
							{#if isTeacher}
								{@render criterionControls(categoryIndex)}
							{/if}
						</div>
					</div>
					{#each columns as column (column.id)}
						{@const level = levelFor(category.id, column.id)}
						{#if level}
							<div class="space-y-1">
								<span class="block text-xs font-medium text-surface-700-300">
									{levelName(column)}
								</span>
								{@render descriptorCell(category, column, level)}
							</div>
						{/if}
					{/each}
					<div class="rounded-xl bg-surface-100-900">
						{@render phrasesToggle(category)}
						{#if openPhrases.has(category.id)}
							{@render phraseDrawer(category)}
						{/if}
					</div>
				</section>
			{/each}
		</div>
	{/if}

	{#if isTeacher}
		<button
			type="button"
			onclick={() => void addCategory()}
			data-rubric-add-category
			class="touch-target btn w-full preset-tonal sm:w-auto"
		>
			<PlusIcon class="size-4" aria-hidden="true" />
			{m.rubrics_add_category()}
		</button>
	{/if}
</section>

<style>
	textarea {
		field-sizing: content;
		max-height: 12rem;
	}
</style>
