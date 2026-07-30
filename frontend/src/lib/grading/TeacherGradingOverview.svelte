<script lang="ts">
	import BookOpenIcon from '@lucide/svelte/icons/book-open';
	import ChartNoAxesColumnIncreasingIcon from '@lucide/svelte/icons/chart-no-axes-column-increasing';
	import ChevronRightIcon from '@lucide/svelte/icons/chevron-right';
	import CircleCheckIcon from '@lucide/svelte/icons/circle-check';
	import CircleDashedIcon from '@lucide/svelte/icons/circle-dashed';
	import FilePenLineIcon from '@lucide/svelte/icons/file-pen-line';
	import SendIcon from '@lucide/svelte/icons/send';
	import UserCheckIcon from '@lucide/svelte/icons/user-check';
	import UsersIcon from '@lucide/svelte/icons/users';
	import EmptyState from '$lib/components/EmptyState.svelte';
	import TableHeader from '$lib/components/TableHeader.svelte';
	import TableHeaderSpacer from '$lib/components/TableHeaderSpacer.svelte';
	import MetricCard from './MetricCard.svelte';
	import type { ExerciseOverview, GraderWorkload, GradingOverviewSummary } from './overview';
	import { sortExerciseRows, type ExerciseSortKey, type SortDirection } from './table-sort';
	import { m } from '$lib/paraglide/messages';
	import { formatNumber } from '$lib/utils/number';

	let {
		slug,
		rows,
		workloads,
		summary
	}: {
		slug: string;
		rows: ExerciseOverview[];
		workloads: GraderWorkload[];
		summary: GradingOverviewSummary;
	} = $props();

	let sortKey = $state<ExerciseSortKey>('exercise');
	let sortDirection = $state<SortDirection>('asc');
	let activeSortKey = $state<ExerciseSortKey>('exercise');
	const sortedRows = $derived(sortExerciseRows(rows, sortKey, sortDirection));

	function toggleSort(key: ExerciseSortKey) {
		activeSortKey = key;
		if (sortKey === key) sortDirection = sortDirection === 'asc' ? 'desc' : 'asc';
		else {
			sortKey = key;
			sortDirection = key === 'exercise' ? 'asc' : 'desc';
		}
	}

	function workloadSummary(workload: GraderWorkload): string {
		return [
			`${formatNumber(workload.sent)} ${m.grading_queue_status_sent()}`,
			`${formatNumber(workload.ready)} ${m.grading_queue_status_ready()}`,
			`${formatNumber(workload.draft)} ${m.grading_queue_status_draft()}`,
			`${formatNumber(workload.notStarted)} ${m.grading_stat_not_started()}`
		].join(', ');
	}
</script>

<div class="mx-auto w-full max-w-6xl space-y-8 p-4 md:p-8">
	<h2 class="sr-only">{m.grading_nav_overview()}</h2>
	<div class="grid grid-cols-2 gap-3 sm:grid-cols-5">
		<MetricCard label={m.grading_stat_assigned()} value={summary.assigned} />
		<MetricCard label={m.grading_stat_not_started()} value={summary.notStarted} />
		<MetricCard label={m.grading_queue_status_draft()} value={summary.draft} />
		<MetricCard label={m.grading_queue_status_ready()} value={summary.ready} tone="primary" />
		<MetricCard label={m.grading_queue_status_sent()} value={summary.sent} tone="success" />
	</div>

	<section class="space-y-3">
		<h3 class="flex items-center gap-2 text-lg font-semibold dark:text-surface-100">
			<ChartNoAxesColumnIncreasingIcon class="size-4 text-surface-600-400" aria-hidden="true" />
			{m.grading_progress_title()}
		</h3>
		{#if rows.length === 0}
			<EmptyState title={m.grading_index_empty_title()} body={m.grading_index_empty_body()} />
		{:else}
			<div class="overflow-clip rounded-xl border border-surface-300-700">
				<table class="hidden w-full table-fixed text-sm md:[display:table]">
					<colgroup>
						<col class="w-1/4" />
						<col span="6" />
						<col class="w-12" />
					</colgroup>
					<thead class="sticky top-0 z-10" style:top="var(--grading-tabs-height, 0px)">
						<TableHeaderSpacer colspan={8} />
						<tr>
							{@render header(
								'exercise',
								m.grading_column_exercise(),
								BookOpenIcon,
								'left',
								'rounded-tl-xl',
								'px-4'
							)}
							{@render header('assigned', m.grading_stat_assigned(), UsersIcon, 'left')}
							{@render header('notStarted', m.grading_stat_not_started(), CircleDashedIcon, 'left')}
							{@render header('draft', m.grading_queue_status_draft(), FilePenLineIcon, 'left')}
							{@render header('ready', m.grading_queue_status_ready(), CircleCheckIcon, 'left')}
							{@render header('sent', m.grading_queue_status_sent(), SendIcon, 'left')}
							{@render header('graders', m.grading_column_graders(), UserCheckIcon, 'left')}
							<TableHeader
								label={m.submissions_open()}
								labelVisibility="never"
								align="right"
								compact
								class="rounded-tr-xl"
								contentClass="justify-end pr-3"
							>
								{#snippet icon()}{/snippet}
							</TableHeader>
						</tr></thead
					>
					<tbody class="divide-y divide-surface-300 dark:divide-surface-50/5">
						{#each sortedRows as row (row.exerciseId)}
							<tr class="group hover:bg-surface-100-900">
								<td class="px-4 py-3"
									><a
										href={`/${slug}/grading/submissions?exercise=${row.exerciseId}`}
										class="block font-medium dark:text-surface-100"
										>{row.title}<span class="mt-0.5 block text-xs font-normal text-surface-500"
											>{m.rubrics_max_total({ points: row.maxTotal })}</span
										></a
									></td
								>
								<td class="px-3 py-3 text-left font-display tabular-nums"
									>{formatNumber(row.assigned)}</td
								>
								<td class="px-3 py-3 text-left font-display tabular-nums"
									>{formatNumber(row.notStarted)}</td
								>
								<td class="px-3 py-3 text-left font-display tabular-nums"
									>{formatNumber(row.draft)}</td
								>
								<td
									class="px-3 py-3 text-left font-display font-medium text-primary-700-300 tabular-nums"
									>{formatNumber(row.ready)}</td
								>
								<td
									class="px-3 py-3 text-left font-display text-success-900 tabular-nums dark:text-success-300"
									>{formatNumber(row.sent)}</td
								>
								<td class="px-3 py-3 text-left font-display tabular-nums"
									>{formatNumber(row.graders)}</td
								>
								<td class="pr-3 text-right"
									><a
										href={`/${slug}/grading/submissions?exercise=${row.exerciseId}`}
										aria-label={m.submissions_open()}
										class="inline-flex rounded p-1 text-surface-500 group-hover:text-surface-800-200"
										><ChevronRightIcon class="size-4" /></a
									></td
								>
							</tr>
						{/each}
					</tbody>
				</table>
				<ul class="divide-y divide-surface-300 md:hidden dark:divide-surface-50/5">
					{#each sortedRows as row (row.exerciseId)}
						<li>
							<a
								href={`/${slug}/grading/submissions?exercise=${row.exerciseId}`}
								class="block space-y-3 p-4 active:bg-surface-100-900"
							>
								<div class="flex items-start justify-between gap-3">
									<div class="min-w-0">
										<div class="truncate font-medium dark:text-surface-100">{row.title}</div>
										<div class="text-xs text-surface-500">
											{m.rubrics_max_total({ points: row.maxTotal })}
										</div>
									</div>
									<ChevronRightIcon class="mt-0.5 size-4 shrink-0 text-surface-500" />
								</div>
								<dl class="grid grid-cols-5 gap-2 text-left text-xs">
									{@render count(m.grading_stat_assigned(), row.assigned)}
									{@render count(m.grading_stat_not_started(), row.notStarted)}
									{@render count(m.grading_queue_status_draft(), row.draft)}
									{@render count(m.grading_queue_status_ready(), row.ready, 'text-primary-700-300')}
									{@render count(
										m.grading_queue_status_sent(),
										row.sent,
										'text-success-900 dark:text-success-300'
									)}
								</dl>
							</a>
						</li>
					{/each}
				</ul>
			</div>
		{/if}
	</section>

	{#if workloads.length > 0}
		<section class="space-y-3">
			<div class="flex flex-wrap items-center gap-x-4 gap-y-1">
				<div class="flex items-center gap-2">
					<UsersIcon class="size-4 text-surface-600" />
					<h3 class="text-lg font-semibold dark:text-surface-100">{m.grading_workload_title()}</h3>
				</div>
				<ul class="flex items-center gap-3 text-xs text-surface-600-400">
					<li class="flex items-center gap-1.5">
						<span class="size-2 rounded-full bg-success-500" aria-hidden="true"
						></span>{m.grading_queue_status_sent()}
					</li>
					<li class="flex items-center gap-1.5">
						<span class="size-2 rounded-full bg-primary-500" aria-hidden="true"
						></span>{m.grading_queue_status_ready()}
					</li>
					<li class="flex items-center gap-1.5">
						<span class="size-2 rounded-full bg-surface-400-600" aria-hidden="true"
						></span>{m.grading_queue_status_draft()}
					</li>
				</ul>
			</div>
			<ul class="grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
				{#each workloads as workload (workload.userId)}
					<li class="space-y-2.5 rounded-xl border border-surface-300-700 p-3 text-sm">
						<div class="flex items-center justify-between gap-3">
							<span class="truncate font-medium dark:text-surface-100">{workload.name}</span><span
								class="shrink-0 text-xs text-surface-600-400 tabular-nums"
								>{m.grading_workload_count({ count: workload.total })}</span
							>
						</div>
						{#if workload.total > 0}
							<div
								role="img"
								aria-label={workloadSummary(workload)}
								class="flex h-1.5 overflow-hidden rounded-full bg-surface-200-800"
							>
								<div
									class="bg-success-500"
									style:width={`${(workload.sent / workload.total) * 100}%`}
								></div>
								<div
									class="bg-primary-500"
									style:width={`${(workload.ready / workload.total) * 100}%`}
								></div>
								<div
									class="bg-surface-400-600"
									style:width={`${(workload.draft / workload.total) * 100}%`}
								></div>
							</div>
							<ul class="flex flex-wrap gap-1.5">
								{#each workload.exercises as exercise (exercise.exerciseId)}<li>
										<a
											href={`/${slug}/grading/submissions?exercise=${exercise.exerciseId}&assignee=${workload.userId}`}
											class="inline-flex max-w-full items-center gap-1.5 rounded-full border border-surface-300-700 px-2.5 py-1 text-xs hover:bg-surface-100 dark:hover:bg-surface-800"
											><span class="truncate">{exercise.title}</span><span
												class="shrink-0 font-display text-surface-600-400 tabular-nums"
												>{formatNumber(exercise.sent)}/{formatNumber(exercise.count)}</span
											></a
										>
									</li>{/each}
							</ul>
						{:else}<p class="text-xs text-surface-600-400">{m.grading_workload_idle()}</p>{/if}
					</li>
				{/each}
			</ul>
		</section>
	{/if}
</div>

{#snippet header(
	key: ExerciseSortKey,
	label: string,
	Icon: typeof BookOpenIcon,
	align: 'left' | 'right' = 'right',
	cellClass = '',
	contentClass = 'px-2'
)}
	<TableHeader
		{label}
		direction={sortKey === key ? sortDirection : null}
		active={activeSortKey === key}
		onsort={() => toggleSort(key)}
		onactive={() => (activeSortKey = key)}
		compact
		{align}
		class={cellClass}
		{contentClass}
	>
		{#snippet icon(iconClass)}<Icon class={iconClass} aria-hidden="true" />{/snippet}
	</TableHeader>
{/snippet}

{#snippet count(label: string, value: number, valueClass = '')}
	<div>
		<dt class="text-surface-500">{label}</dt>
		<dd class={`font-display font-medium tabular-nums ${valueClass}`}>{formatNumber(value)}</dd>
	</div>
{/snippet}
