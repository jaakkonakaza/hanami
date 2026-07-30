<script lang="ts">
	import { Avatar } from '@skeletonlabs/skeleton-svelte';
	import SendIcon from '@lucide/svelte/icons/send';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import SearchPaletteDialog from '$lib/components/SearchPaletteDialog.svelte';
	import { studentAvatarClass } from '$lib/components/avatar';
	import { btnPrimary, cn } from '$lib/utils/tailwind';
	import { initials } from '$lib/utils/name';
	import { m } from '$lib/paraglide/messages';
	import LanguageChips from '$lib/grading/LanguageChips.svelte';
	import StatusPill from '$lib/grading/StatusPill.svelte';
	import SubmissionTags from '$lib/aplus/SubmissionTags.svelte';
	import { languagesOf, queueEntryName } from '$lib/grading/queueEntry';
	import type { GradingQueue, GradingQueueEntry } from '$lib/grading/queue';
	import type { AssessmentBatchSummary } from '$lib/grading/ready-assessment-pages';
	import { onDestroy } from 'svelte';

	let {
		entries,
		currentStudentId,
		query = $bindable(''),
		total,
		summary,
		hasMore = false,
		searchFailed = false,
		onSelect,
		onPrepare,
		onQueryChange,
		onLoadMore,
		onRetrySearch,
		loading = false,
		exerciseName,
		isTeacher,
		sending,
		batchResults,
		batchError,
		onSendReady,
		onclose
	}: {
		entries: GradingQueueEntry[];
		currentStudentId: number | null;
		query?: string;
		total: number;
		summary: GradingQueue['summary'];
		hasMore?: boolean;
		searchFailed?: boolean;
		onSelect: (studentId: number) => Promise<boolean>;
		onPrepare?: (studentId: number) => void;
		onQueryChange: (query: string) => void;
		onLoadMore: () => void;
		onRetrySearch: () => void;
		loading?: boolean;
		exerciseName: string;
		isTeacher: boolean;
		sending: boolean;
		batchResults: AssessmentBatchSummary | null;
		batchError: boolean;
		onSendReady: () => void;
		onclose: () => void;
	} = $props();

	let palette = $state<ReturnType<typeof SearchPaletteDialog>>();
	let selecting = $state(false);
	const busy = $derived(loading || selecting);

	const results = $derived(entries);
	const readyCount = $derived(summary.ready);
	const sentCount = $derived(summary.sent);
	let prepareTimeout: ReturnType<typeof setTimeout> | undefined;
	onDestroy(() => clearTimeout(prepareTimeout));

	function queuePrepare(studentId: number) {
		clearTimeout(prepareTimeout);
		prepareTimeout = setTimeout(() => onPrepare?.(studentId), 100);
	}

	function cancelPrepare() {
		clearTimeout(prepareTimeout);
		prepareTimeout = undefined;
	}

	async function choose(studentId: number) {
		if (busy) return;
		selecting = true;
		let selected = false;
		try {
			selected = await onSelect(studentId);
		} finally {
			selecting = false;
		}
		if (selected) onclose();
	}

	function requestClose() {
		if (!busy) onclose();
	}
</script>

<SearchPaletteDialog
	title={m.students_switch()}
	placeholder={m.students_search_placeholder()}
	bind:query
	items={results}
	key={(result) => result.studentId}
	optionIdPrefix="grading-switcher-option"
	loading={busy}
	onSelect={(index) => void choose(results[index].studentId)}
	oninput={() => {
		palette?.reset();
		onQueryChange(query);
	}}
	bind:this={palette}
	onclose={requestClose}
>
	{#snippet header()}
		<div class="space-y-2 border-b border-surface-300-700 px-4 py-3">
			<div class="flex items-start justify-between gap-3">
				<div class="min-w-0">
					<p class="truncate text-sm font-medium dark:text-surface-100">{exerciseName}</p>
					<p class="text-xs text-surface-600-400">
						{m.grading_queue_progress({
							sent: sentCount,
							ready: readyCount,
							total: summary.total
						})}
					</p>
				</div>
				{#if isTeacher}
					<button
						type="button"
						onclick={onSendReady}
						disabled={busy || sending || readyCount === 0}
						aria-label={m.grading_queue_send_ready({ count: readyCount })}
						class={cn(btnPrimary, 'shrink-0 gap-2')}
					>
						{#if sending}
							<LoaderIcon class="size-3.5 animate-spin" aria-hidden="true" />
						{:else}
							<SendIcon class="size-3.5" aria-hidden="true" />
						{/if}
						<span class="max-sm:hidden">{m.grading_queue_send_ready({ count: readyCount })}</span>
					</button>
				{/if}
			</div>
			{#if busy}
				<span class="sr-only" role="status">{m.students_switch_loading()}</span>
			{/if}
			{#if query.trim()}
				<p class="text-xs text-surface-600-400">
					{m.assignments_results({ shown: results.length, total })}
				</p>
			{/if}
			<div aria-live="polite">
				{#if batchError}
					<p class="text-xs text-error-700 dark:text-error-400" role="alert">
						{m.grading_queue_batch_error()}
					</p>
				{:else if batchResults}
					<p class="text-xs text-surface-600-400">
						{m.grading_queue_assessment_batch_result(batchResults)}
					</p>
				{/if}
			</div>
		</div>
	{/snippet}
	{#snippet row(result, index, ctx)}
		{@const name = queueEntryName(result)}
		<button
			type="button"
			disabled={busy}
			{...ctx.optionAttrs(index)}
			onclick={() => void choose(result.studentId)}
			onpointerenter={() => {
				ctx.setActive(index);
				queuePrepare(result.studentId);
			}}
			onpointerleave={cancelPrepare}
			onfocus={() => queuePrepare(result.studentId)}
			onblur={cancelPrepare}
			class={cn(
				'flex w-full items-center gap-3 rounded-xl p-2.5 text-left disabled:opacity-50',
				index === ctx.activeIndex && 'bg-surface-200-800'
			)}
		>
			<Avatar class={cn(studentAvatarClass, 'size-9')}>
				<Avatar.Fallback>{initials(name)}</Avatar.Fallback>
			</Avatar>
			<span class="min-w-0 flex-1">
				<span class="block truncate font-medium dark:text-surface-100">{name}</span>
				{#if result.members.length > 1 || languagesOf(result).length > 0}
					<span
						class="flex items-center gap-1 truncate text-xs text-surface-700 dark:text-surface-400"
					>
						{#if result.members.length > 1}
							{m.grading_queue_group({ count: result.members.length })}
						{/if}
						<LanguageChips languages={languagesOf(result)} variant="switcher" />
					</span>
				{/if}
				<SubmissionTags tags={result.submissionTags} compact />
			</span>
			<span class="flex shrink-0 items-center gap-2">
				{#if result.assessmentPoints !== null}
					<span class="font-display text-xs text-surface-600-400">
						{result.assessmentPoints}p
					</span>
				{/if}
				<StatusPill status={result.assessmentStatus} variant="switcher" />
			</span>
			{#if result.studentId === currentStudentId}
				<span
					class="shrink-0 rounded-full bg-primary-500/90 px-2 py-1 text-xs text-primary-contrast-500"
				>
					{m.students_selected()}
				</span>
			{/if}
		</button>
	{/snippet}
	{#snippet emptyState()}
		<div class="p-4 text-center text-sm text-surface-700" role="status">
			{m.students_switch_empty()}
		</div>
	{/snippet}
	{#snippet footer()}
		{#if searchFailed || hasMore}
			<div class="flex justify-center border-t border-surface-300-700 p-3">
				<button
					type="button"
					onclick={searchFailed ? onRetrySearch : onLoadMore}
					disabled={busy}
					class="btn preset-outlined-surface-300-700 btn-sm disabled:opacity-60"
				>
					{searchFailed ? m.common_retry() : m.assignments_show_more()}
				</button>
			</div>
		{/if}
	{/snippet}
</SearchPaletteDialog>
