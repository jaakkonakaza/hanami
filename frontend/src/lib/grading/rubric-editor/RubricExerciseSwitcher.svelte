<script lang="ts">
	import SearchPaletteDialog from '$lib/components/SearchPaletteDialog.svelte';
	import type { RubricExerciseOption } from '$lib/grading/rubric-model';
	import { localized } from '$lib/grading/rubric';
	import { m } from '$lib/paraglide/messages';
	import { getLocale } from '$lib/paraglide/runtime';
	import { cn } from '$lib/utils/tailwind';

	let {
		exercises,
		currentExerciseId,
		currentDirty,
		onselect,
		onclose,
		returnFocus
	}: {
		exercises: RubricExerciseOption[];
		currentExerciseId: number;
		currentDirty: boolean;
		onselect: (exerciseId: number) => void;
		onclose: () => void;
		returnFocus?: HTMLElement | null;
	} = $props();

	const locale = getLocale();
	let query = $state('');
	let palette = $state<ReturnType<typeof SearchPaletteDialog>>();
	const results = $derived.by(() => {
		const normalized = query.trim().toLocaleLowerCase();
		if (!normalized) return exercises;
		return exercises.filter((exercise) =>
			[
				...Object.values(exercise.name),
				...Object.values(exercise.weekName),
				exercise.rubric?.title ?? ''
			]
				.join(' ')
				.toLocaleLowerCase()
				.includes(normalized)
		);
	});

	function choose(exerciseId: number) {
		onselect(exerciseId);
		onclose();
	}

	function modeLabel(exercise: RubricExerciseOption): string {
		if (!exercise.rubric) return m.rubrics_exercise_no_rubric();
		switch (exercise.rubric.type) {
			case 'matrix':
				return m.rubrics_type_matrix();
			case 'points':
				return m.rubrics_type_points();
			case 'scale':
				return m.rubrics_type_scale();
		}
	}
</script>

<SearchPaletteDialog
	title={m.rubrics_exercise_switch()}
	placeholder={m.rubrics_exercise_search()}
	bind:query
	items={results}
	key={(exercise) => exercise.id}
	optionIdPrefix="rubric-exercise-option"
	onSelect={(index) => choose(results[index].id)}
	oninput={() => palette?.reset()}
	bind:this={palette}
	{onclose}
	{returnFocus}
>
	{#snippet row(exercise, index, ctx)}
		<button
			type="button"
			{...ctx.optionAttrs(index)}
			onclick={() => choose(exercise.id)}
			onpointerenter={() => ctx.setActive(index)}
			class={cn(
				'block w-full rounded-xl px-1 py-1.5 text-left',
				index === ctx.activeIndex && 'bg-surface-100-900'
			)}
		>
			{#if index === 0 || localized(results[index - 1].weekName, locale) !== localized(exercise.weekName, locale)}
				<span class="mb-1.5 block px-2 pt-1 text-xs font-semibold text-surface-600-400">
					{localized(exercise.weekName, locale)}
				</span>
			{/if}
			<span
				class={cn(
					'grid grid-cols-[minmax(0,1fr)_auto] items-center gap-3 rounded-lg border border-surface-300-700 px-3 py-2.5',
					index === ctx.activeIndex && 'border-primary-400 bg-primary-50 dark:bg-primary-950/40'
				)}
			>
				<span class="min-w-0">
					<span class="block truncate text-sm font-semibold dark:text-surface-100">
						{exercise.rubric?.title || localized(exercise.name, locale) || m.rubrics_untitled()}
					</span>
					{#if exercise.rubric}
						<span class="block truncate text-xs text-surface-600-400">
							{localized(exercise.name, locale)}
						</span>
					{/if}
					<span class="mt-1 flex flex-wrap items-center gap-1.5 text-xs text-surface-600-400">
						<span class="rounded-full bg-surface-200-800 px-2 py-0.5 font-medium">
							{modeLabel(exercise)}
						</span>
						<span>
							{m.rubrics_max_total({
								points: exercise.rubric?.maxTotal ?? exercise.maxPoints
							})}
						</span>
					</span>
				</span>
				<span class="shrink-0 self-center text-right">
					{#if exercise.id === currentExerciseId}
						<span
							class="rounded-full bg-primary-100 px-2 py-1 text-xs font-medium text-primary-950 dark:bg-primary-900 dark:text-primary-200"
						>
							{currentDirty ? m.common_unsaved_changes() : m.common_saved()}
						</span>
					{:else if exercise.rubric}
						<span class="text-xs text-surface-500">{m.common_saved()}</span>
					{/if}
				</span>
			</span>
		</button>
	{/snippet}
	{#snippet emptyState()}
		<div class="p-4 text-center text-sm text-surface-700" role="status">
			{m.rubrics_exercise_empty()}
		</div>
	{/snippet}
</SearchPaletteDialog>
