<script lang="ts">
	import CalendarClockIcon from '@lucide/svelte/icons/calendar-clock';
	import CircleDotIcon from '@lucide/svelte/icons/circle-dot';
	import GaugeIcon from '@lucide/svelte/icons/gauge';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import MoreHorizontalIcon from '@lucide/svelte/icons/more-horizontal';
	import SendIcon from '@lucide/svelte/icons/send';
	import SquarePenIcon from '@lucide/svelte/icons/square-pen';
	import UserCheckIcon from '@lucide/svelte/icons/user-check';
	import UsersIcon from '@lucide/svelte/icons/users';
	import SubmissionTags from '$lib/aplus/SubmissionTags.svelte';
	import SingleSelectCombobox from '$lib/components/SingleSelectCombobox.svelte';
	import TableHeader from '$lib/components/TableHeader.svelte';
	import TableHeaderSpacer from '$lib/components/TableHeaderSpacer.svelte';
	import LanguageChips from '$lib/grading/LanguageChips.svelte';
	import StatusPill from '$lib/grading/StatusPill.svelte';
	import type { GradingQueueEntry } from '$lib/grading/queue';
	import { languagesOf, memberNames } from '$lib/grading/queueEntry';
	import type { SortDirection, SubmissionSortKey } from '$lib/grading/table-sort';
	import { m } from '$lib/paraglide/messages';
	import { formatDateTime } from '$lib/utils/date';

	type Option = { value: string; label: string };

	let {
		rows,
		aplusMaxPoints,
		rubricMaxPoints,
		assigneeOptions,
		assigneeByStudent,
		sendingIds,
		sendingAll,
		busy = false,
		sortKey,
		sortDirection,
		activeSortKey,
		reviewHref,
		claimedTagsOf,
		graderName,
		onAssigneeChange,
		onSend,
		onSort,
		onSortFocus,
		readOnly = false
	}: {
		rows: GradingQueueEntry[];
		aplusMaxPoints: number;
		rubricMaxPoints: number | null;
		assigneeOptions: Option[];
		assigneeByStudent: Record<number, number | null>;
		sendingIds: Record<number, true>;
		sendingAll: boolean;
		busy?: boolean;
		sortKey: SubmissionSortKey;
		sortDirection: SortDirection;
		activeSortKey: SubmissionSortKey;
		reviewHref: (row: GradingQueueEntry) => string;
		claimedTagsOf: (row: GradingQueueEntry) => string[];
		graderName: (userId: number) => string;
		onAssigneeChange: (studentId: number, value: string) => void;
		onSend: (studentId: number) => void;
		onSort: (key: SubmissionSortKey) => void;
		onSortFocus: (key: SubmissionSortKey) => void;
		/** Assistants may read the whole queue but only teachers reassign or send from it. */
		readOnly?: boolean;
	} = $props();

	const isSending = (studentId: number) => sendingIds[studentId] === true;
</script>

{#snippet mobileCellLabel(label: string)}
	<span
		class="mb-1 block text-[0.625rem] leading-none font-medium tracking-[0.04em] text-surface-600-400 uppercase md:hidden"
	>
		{label}
	</span>
{/snippet}

<div class="overflow-clip rounded-xl border border-surface-300-700">
	<table class="block w-full table-fixed text-sm md:table">
		<colgroup>
			<col class="w-1/4" />
			<col class="w-40" />
			<col class="w-24" />
			<col />
			<col class="w-24" />
			<col class="w-32" />
		</colgroup>
		<thead
			class="sticky top-0 z-10 hidden md:table-header-group"
			style:top="var(--grading-tabs-height, 0px)"
		>
			<TableHeaderSpacer colspan={6} />
			<tr>
				{@render submissionHeader(
					'students',
					m.assignments_column_students(),
					UsersIcon,
					'left',
					'w-1/4 rounded-tl-xl',
					'px-4'
				)}
				{@render submissionHeader(
					'submission',
					m.submissions_column_submission(),
					CalendarClockIcon,
					'left',
					'w-40'
				)}
				{@render submissionHeader(
					'points',
					m.submissions_column_points(),
					GaugeIcon,
					'right',
					'w-24'
				)}
				{@render submissionHeader('assignee', m.assignments_column_assignee(), UserCheckIcon)}
				{@render submissionHeader(
					'status',
					m.submissions_column_status(),
					CircleDotIcon,
					'left',
					'w-24'
				)}
				<TableHeader
					label={m.submissions_column_actions()}
					labelVisibility="never"
					align="right"
					compact
					class="w-32 rounded-tr-xl"
					contentClass="px-4"
				>
					{#snippet icon(iconClass)}
						<MoreHorizontalIcon class={iconClass} aria-hidden="true" />
					{/snippet}
				</TableHeader>
			</tr>
		</thead>
		<tbody class="block divide-y divide-surface-300 md:table-row-group dark:divide-surface-50/5">
			{#each rows as row (row.studentId)}
				<tr
					class="submission-row grid grid-cols-[minmax(0,1fr)_auto] gap-x-3 gap-y-3 p-4 hover:bg-surface-100-900 md:table-row md:p-0"
				>
					<td data-submission-cell="student" class="min-w-0 md:px-4 md:py-3"
						>{@render mobileCellLabel(m.assignments_column_students())}
						{@render studentCell(row)}</td
					>
					<td data-submission-cell="submission" class="min-w-0 md:px-3 md:py-3"
						>{@render mobileCellLabel(m.submissions_column_submission())}
						{@render submissionCell(row)}</td
					>
					<td
						data-submission-cell="points"
						class="self-center text-right font-display tabular-nums md:px-3 md:py-3"
						>{@render mobileCellLabel(m.submissions_column_points())}
						{@render pointsCell(row)}</td
					>
					<td data-submission-cell="assignee" class="min-w-0 md:px-3 md:py-2"
						>{@render mobileCellLabel(m.assignments_column_assignee())}
						{@render assigneeSelect(row)}</td
					>
					<td data-submission-cell="status" class="justify-self-end md:px-3 md:py-3"
						>{@render mobileCellLabel(m.submissions_column_status())}
						{@render status(row)}</td
					>
					<td data-submission-cell="actions" class="self-center md:px-4 md:py-2"
						>{@render mobileCellLabel(m.submissions_column_actions())}
						<div class="flex items-center justify-end gap-1.5">{@render actions(row)}</div></td
					>
				</tr>
			{/each}
		</tbody>
	</table>
</div>

{#snippet studentCell(row: GradingQueueEntry)}
	<a
		href={reviewHref(row)}
		class="block truncate font-medium hover:underline dark:text-surface-100"
	>
		{memberNames(row)}
	</a>
	<div class="mt-1 flex flex-wrap items-center gap-1">
		<LanguageChips languages={languagesOf(row)} variant="submissions" />
		<SubmissionTags tags={claimedTagsOf(row)} compact />
	</div>
{/snippet}

{#snippet submissionCell(row: GradingQueueEntry)}
	{#if row.submissionId === null}
		<span class="text-xs text-surface-600-400">{m.submissions_none()}</span>
	{:else}
		<span class="block text-xs dark:text-surface-100"
			>{row.submissionTime === null ? '' : formatDateTime(row.submissionTime)}</span
		>
		{#if row.autoGrade !== null}
			<span class="mt-0.5 block text-xs text-surface-600-400">
				{m.grading_queue_autograder({ grade: row.autoGrade, max: aplusMaxPoints })}
			</span>
		{/if}
	{/if}
{/snippet}

{#snippet pointsCell(row: GradingQueueEntry)}
	{#if row.assessmentPoints !== null}
		{row.assessmentPoints}<span
			class="text-surface-500"
			title={rubricMaxPoints === null ? m.submissions_rubric_max_unknown() : undefined}
			>/{rubricMaxPoints ?? '?'}</span
		>
	{/if}
{/snippet}

{#snippet assigneeSelect(row: GradingQueueEntry)}
	{#if readOnly}
		<p class="truncate text-sm text-surface-800-200">
			{assigneeByStudent[row.studentId] == null
				? m.assignments_unassigned()
				: graderName(assigneeByStudent[row.studentId]!)}
		</p>
	{:else}
		<SingleSelectCombobox
			label={`${m.assignments_column_assignee()}: ${memberNames(row)}`}
			labelHidden
			placeholder={m.assignments_unassigned()}
			options={assigneeOptions}
			value={assigneeByStudent[row.studentId] == null
				? 'unassigned'
				: String(assigneeByStudent[row.studentId])}
			onchange={(value) => onAssigneeChange(row.studentId, value === 'unassigned' ? '' : value)}
			disabled={busy}
			compact
		/>
	{/if}
	{#if assigneeByStudent[row.studentId] == null && row.graderUserId !== null}
		<p class="mt-1 text-xs text-surface-600-400">
			{m.submissions_grader_claim({ name: graderName(row.graderUserId) })}
		</p>
	{/if}
{/snippet}

{#snippet status(row: GradingQueueEntry)}
	{#if row.assessmentStatus === null}
		<span
			class="inline-block rounded-full bg-surface-200-800 px-2 py-0.5 text-xs whitespace-nowrap text-surface-700-300"
			>{m.grading_stat_not_started()}</span
		>
	{:else}
		<StatusPill status={row.assessmentStatus} variant="submissions" />
	{/if}
{/snippet}

{#snippet actions(row: GradingQueueEntry)}
	<a
		href={reviewHref(row)}
		aria-label={`${m.submissions_open_review()}: ${memberNames(row)}`}
		title={m.submissions_open_review()}
		class="touch-target btn-icon preset-tonal btn-icon-sm"
	>
		<SquarePenIcon class="size-4" aria-hidden="true" />
	</a>
	{#if row.assessmentStatus === 'READY' && !readOnly}
		<button
			type="button"
			onclick={() => onSend(row.studentId)}
			disabled={busy || isSending(row.studentId) || sendingAll}
			aria-label={`${m.grading_queue_send()}: ${memberNames(row)}`}
			title={m.grading_queue_send()}
			class="btn preset-tonal btn-sm"
		>
			{#if isSending(row.studentId)}<LoaderIcon
					class="size-4 animate-spin"
					aria-hidden="true"
				/>{:else}<SendIcon class="size-4" aria-hidden="true" />{/if}
			{m.grading_queue_send()}
		</button>
	{/if}
{/snippet}

{#snippet submissionHeader(
	key: SubmissionSortKey,
	label: string,
	Icon: typeof UsersIcon,
	align: 'left' | 'right' = 'left',
	cellClass = '',
	contentClass = ''
)}
	<TableHeader
		{label}
		direction={sortKey === key ? sortDirection : null}
		active={activeSortKey === key}
		onsort={() => onSort(key)}
		onactive={() => onSortFocus(key)}
		disabled={busy}
		compact
		{align}
		class={cellClass}
		{contentClass}
	>
		{#snippet icon(iconClass)}<Icon class={iconClass} aria-hidden="true" />{/snippet}
	</TableHeader>
{/snippet}

<style>
	@media (width < 48rem) {
		.submission-row {
			grid-template-areas:
				'student status'
				'submission points'
				'assignee actions';
		}

		[data-submission-cell='student'] {
			grid-area: student;
		}

		[data-submission-cell='submission'] {
			grid-area: submission;
		}

		[data-submission-cell='points'] {
			grid-area: points;
		}

		[data-submission-cell='assignee'] {
			grid-area: assignee;
		}

		[data-submission-cell='status'] {
			grid-area: status;
		}

		[data-submission-cell='actions'] {
			grid-area: actions;
		}
	}
</style>
