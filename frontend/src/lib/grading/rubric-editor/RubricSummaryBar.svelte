<script lang="ts">
	import { SegmentedControl } from '@skeletonlabs/skeleton-svelte';
	import CircleAlertIcon from '@lucide/svelte/icons/circle-alert';
	import CircleCheckIcon from '@lucide/svelte/icons/circle-check';
	import TriangleAlertIcon from '@lucide/svelte/icons/triangle-alert';
	import {
		segmentedControlClass,
		segmentedIndicatorClass,
		segmentedItemClass,
		segmentedItemTextClass
	} from '$lib/components/segmented-control';
	import type { Rubric, RubricAggregation } from '$lib/grading/rubric-model';
	import { rubricExerciseMaximumValid } from '$lib/grading/rubric-model';
	import { gradeTotalMax } from '$lib/grading/rubric';
	import { noFullColumn } from '$lib/grading/rubric-editor/rubric-editor';
	import { m } from '$lib/paraglide/messages';
	import { cn } from '$lib/utils/tailwind';

	let {
		rubric,
		exerciseMaxPoints,
		isTeacher,
		onmatchmaximum,
		onaggregationchange
	}: {
		rubric: Rubric;
		/** Null when the exercise is missing from the snapshot; the comparison is skipped then. */
		exerciseMaxPoints: number | null;
		isTeacher: boolean;
		onmatchmaximum: () => void;
		onaggregationchange: (aggregation: RubricAggregation) => void;
	} = $props();

	const total = $derived(gradeTotalMax(rubric));
	const average = $derived(rubric.aggregation === 'average');
	const hasTarget = $derived(rubricExerciseMaximumValid(exerciseMaxPoints));
	const matches = $derived(hasTarget && total === exerciseMaxPoints);
	/**
	 * Average mode matches by moving its single output maximum. Splitting the exercise maximum
	 * in sum mode instead needs at least one point per criterion to succeed.
	 */
	const canMatch = $derived(
		hasTarget &&
			(average ||
				(rubric.categories.length > 0 && rubric.categories.length <= (exerciseMaxPoints ?? 0)))
	);
	const columnWarning = $derived(rubric.type === 'matrix' && noFullColumn(rubric));
	const summary = $derived.by(() => {
		if (average && (matches || !hasTarget)) return m.rubrics_summary_average({ points: total });
		if (!hasTarget) return m.rubrics_total({ points: total });
		return m.rubrics_summary_total({ total, max: exerciseMaxPoints ?? total });
	});
</script>

<div
	class="flex flex-wrap items-center gap-3 rounded-xl border border-surface-300-700 bg-surface-50-950 px-3 py-2 text-sm sm:px-4"
>
	<SegmentedControl
		class="shrink-0"
		value={rubric.aggregation}
		onValueChange={(details) => {
			const aggregation = details.value as RubricAggregation;
			if (aggregation !== rubric.aggregation) onaggregationchange(aggregation);
		}}
	>
		<SegmentedControl.Label class="sr-only">
			{m.rubrics_aggregation_label()}
		</SegmentedControl.Label>
		<SegmentedControl.Control
			class={cn(segmentedControlClass, 'relative grid h-8 grid-cols-2 rounded-lg')}
		>
			<SegmentedControl.Indicator class={segmentedIndicatorClass} />
			<SegmentedControl.Item
				value="sum"
				disabled={!isTeacher}
				class={cn(segmentedItemClass, 'h-6 px-3 py-0 text-xs')}
			>
				<SegmentedControl.ItemText class={segmentedItemTextClass}>
					{m.rubrics_aggregation_sum()}
				</SegmentedControl.ItemText>
				<SegmentedControl.ItemHiddenInput />
			</SegmentedControl.Item>
			<SegmentedControl.Item
				value="average"
				disabled={!isTeacher}
				class={cn(segmentedItemClass, 'h-6 px-3 py-0 text-xs')}
			>
				<SegmentedControl.ItemText class={segmentedItemTextClass}>
					{m.rubrics_aggregation_average()}
				</SegmentedControl.ItemText>
				<SegmentedControl.ItemHiddenInput />
			</SegmentedControl.Item>
		</SegmentedControl.Control>
	</SegmentedControl>

	<div class="flex min-w-0 flex-1 items-center gap-2" role="status">
		{#if !hasTarget}
			<span class="font-display text-surface-700-300">{summary}</span>
		{:else if matches}
			<CircleCheckIcon
				class="size-4 shrink-0 text-success-700 dark:text-success-400"
				aria-hidden="true"
			/>
			<span class="font-display text-success-900 dark:text-success-300">{summary}</span>
		{:else}
			<CircleAlertIcon
				class="size-4 shrink-0 text-error-700 dark:text-error-400"
				aria-hidden="true"
			/>
			<span class="font-display text-error-700 dark:text-error-400">{summary}</span>
		{/if}
	</div>

	{#if columnWarning}
		<span class="flex shrink-0 items-center gap-1.5 text-warning-950 dark:text-warning-300">
			<TriangleAlertIcon
				class="size-3.5 shrink-0 text-warning-700 dark:text-warning-400"
				aria-hidden="true"
			/>
			{m.rubrics_no_full_column()}
		</span>
	{/if}

	{#if isTeacher && !matches && canMatch}
		<button type="button" class="btn shrink-0 preset-tonal btn-sm" onclick={onmatchmaximum}>
			{average ? m.rubrics_match_exercise_max() : m.rubrics_distribute_evenly()}
		</button>
	{/if}
</div>
