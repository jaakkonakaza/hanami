<script lang="ts">
	import ChevronDownIcon from '@lucide/svelte/icons/chevron-down';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import Alert from '$lib/components/Alert.svelte';
	import EmptyState from '$lib/components/EmptyState.svelte';
	import MetricCard from '$lib/grading/MetricCard.svelte';
	import { m } from '$lib/paraglide/messages';
	import { getToastState } from '$lib/stores/toast.svelte';
	import { pageTitle } from '$lib/utils/page-title';
	import AutoAssignmentDialog from './AutoAssignmentDialog.svelte';
	import SubmissionQueueFilters from './SubmissionQueueFilters.svelte';
	import SubmissionQueueTable from './SubmissionQueueTable.svelte';
	import { SubmissionQueueController } from './submission-queue-controller.svelte';
	import type { GradingSubmissionsPageData } from './submission-page';
	import type { GradingSubmissionsNavbarLiveController } from '$lib/navbar/workspace-navbar';
	import { useWorkspaceNavbarController } from '$lib/navbar/workspace-navbar-context.svelte';
	import { canEditGradingQueue, canOpenRoute } from '$lib/auth/course-role';
	import { onMount, untrack } from 'svelte';
	import { autoAssignExercise, saveAssignments } from '$lib/grading/assignments.remote';
	import { loadGradingQueue, sendAssessment, sendReadyPage } from '$lib/grading/grading.remote';

	let { data }: { data: GradingSubmissionsPageData } = $props();
	const initialData = untrack(() => data);
	const exerciseOptions = $derived(data.exerciseOptions);
	const queue = new SubmissionQueueController(initialData, getToastState(), {
		loadQueue: (input) => loadGradingQueue(input),
		saveAssignments: (input) => saveAssignments(input),
		autoAssign: (input) => autoAssignExercise(input),
		sendAssessment: (input) => sendAssessment(input),
		sendReadyPage: (input) => sendReadyPage(input)
	});
	onMount(() => {
		queue.initialize();
		return () => queue.dispose();
	});
	const title = $derived(pageTitle(m.submissions_title(), data.course?.name));
	// Assistants read the queue to see where their work sits; reassigning and sending stay with
	// teachers, matching the backend, which accepts only teachers on those operations.
	const readOnly = $derived(!canEditGradingQueue(data.course) || data.rubricMaxPoints === null);
	const navbarController: GradingSubmissionsNavbarLiveController = {
		kind: 'grading-submissions',
		get slug() {
			return data.course?.slug ?? '';
		},
		get exerciseId() {
			return data.exerciseId;
		},
		get options() {
			return exerciseOptions.map((exercise) => ({
				value: String(exercise.exerciseId),
				label: exercise.title
			}));
		},
		get readyCount() {
			return queue.summary.ready;
		},
		get autoAssignDisabled() {
			return data.exerciseId === null || queue.summary.total === 0 || queue.interactionBusy;
		},
		get sendDisabled() {
			return queue.summary.ready === 0 || queue.interactionBusy;
		},
		get sendingAll() {
			return queue.sendingAll;
		},
		get readOnly() {
			return readOnly;
		},
		autoAssign: () => (queue.autoDialogOpen = true),
		sendReady: () => void queue.sendReady()
	};
	useWorkspaceNavbarController(navbarController);
</script>

<svelte:head><title>{title}</title></svelte:head>

<div class="mx-auto w-full max-w-6xl space-y-8 p-4 md:p-8">
	<h2 class="sr-only">{m.submissions_title()}</h2>
	{#if exerciseOptions.length === 0 || data.exerciseId === null}
		<EmptyState title={m.grading_index_empty_title()} body={m.grading_index_empty_body()} />
	{:else}
		{#if data.rubricMaxPoints === null}
			<Alert tone="info">
				<p class="font-medium">{m.rubrics_exercise_no_rubric()}</p>
				<p>{m.rubrics_no_rubric_body()}</p>
			</Alert>
		{/if}
		{#if queue.batchError || queue.batchResults}
			<div aria-live="polite">
				{#if queue.batchError}
					<Alert tone="error"><p>{m.grading_queue_batch_error()}</p></Alert>
				{:else if queue.batchResults}
					<Alert
						tone={queue.batchResults.failed > 0 || queue.batchResults.warning > 0
							? 'warning'
							: 'success'}
						><p>
							{m.grading_queue_assessment_batch_result(queue.batchResults)}
						</p></Alert
					>
				{/if}
			</div>
		{/if}

		{#if queue.assistantsWithoutLanguages.length > 0}
			<Alert tone="warning"
				><p>
					{m.assignments_no_languages({
						count: queue.assistantsWithoutLanguages.length
					})}
					{#if canOpenRoute(data.course, '/[courseCode=courseCode]/settings')}
						<a href={`/${queue.slug}/settings`} class="font-medium underline"
							>{m.assignments_no_languages_link()}</a
						>
					{/if}
				</p></Alert
			>
		{/if}

		<div class="grid grid-cols-2 gap-3 sm:grid-cols-5">
			<MetricCard label={m.assignments_summary_total()} value={queue.summary.total} />
			<MetricCard label={m.assignments_unassigned()} value={queue.summary.unassigned} />
			<MetricCard label={m.grading_queue_status_draft()} value={queue.summary.draft} />
			<MetricCard
				label={m.grading_queue_status_ready()}
				value={queue.summary.ready}
				tone="primary"
			/>
			<MetricCard label={m.grading_queue_status_sent()} value={queue.summary.sent} tone="success" />
		</div>

		{#if !data.queue || queue.summary.total === 0}
			<EmptyState body={m.assignments_empty()} />
		{:else}
			<div class="space-y-4">
				<SubmissionQueueFilters
					query={queue.query}
					assignee={queue.assigneeFilter}
					status={queue.statusFilter}
					staff={data.staff}
					claimantIds={queue.claimantIds}
					shown={queue.visibleRows.length}
					total={queue.filteredTotal}
					graderName={queue.graderName}
					onQueryChange={queue.setQuery}
					onAssigneeChange={(value) => queue.setAssigneeFilter(value)}
					onStatusChange={(value) => queue.setStatusFilter(value)}
				/>
				{#if queue.queryFailed}
					<div class="flex flex-col items-center gap-2 py-8 text-sm">
						<p class="text-error-700 dark:text-error-400">{m.assignments_load_error()}</p>
						<button
							type="button"
							onclick={() => queue.retryQuery()}
							class="btn preset-outlined-surface-300-700 btn-sm"
						>
							{m.common_retry()}
						</button>
					</div>
				{:else if queue.queryLoading}
					<div
						class="flex items-center justify-center gap-2 py-10 text-sm text-surface-600-400"
						aria-live="polite"
					>
						<LoaderIcon class="size-4 animate-spin" aria-hidden="true" />
						<span>{m.assignments_loading()}</span>
					</div>
				{:else if queue.visibleRows.length === 0}
					<EmptyState body={m.assignments_no_matching()} />
				{:else}
					<SubmissionQueueTable
						rows={queue.visibleRows}
						aplusMaxPoints={queue.aplusMaxPoints}
						rubricMaxPoints={queue.rubricMaxPoints}
						assigneeOptions={queue.assigneeOptions}
						assigneeByStudent={queue.assigneeByStudent}
						sendingIds={queue.sendingIds}
						sendingAll={queue.sendingAll}
						busy={queue.interactionBusy}
						sortKey={queue.sortKey}
						sortDirection={queue.sortDirection}
						activeSortKey={queue.activeSortKey}
						reviewHref={queue.reviewHref}
						claimedTagsOf={queue.claimedTagsOf}
						graderName={queue.graderName}
						onAssigneeChange={(studentId, value) => void queue.changeAssignee(studentId, value)}
						onSend={(studentId) => void queue.sendOne(studentId)}
						onSort={(key) => queue.toggleSort(key)}
						onSortFocus={(key) => (queue.activeSortKey = key)}
						{readOnly}
					/>
					{#if queue.nextCursor !== null || queue.loadMoreFailed}
						<button
							type="button"
							onclick={() => void queue.showMore()}
							disabled={queue.loadingMore}
							class="mx-auto btn preset-outlined-surface-300-700 btn-sm"
							>{queue.loadMoreFailed ? m.common_retry() : m.assignments_show_more()}<ChevronDownIcon
								class="size-4"
							/></button
						>
					{/if}
				{/if}
			</div>
		{/if}
	{/if}
</div>

{#if queue.autoDialogOpen}
	<AutoAssignmentDialog
		running={queue.autoRunning}
		replaceExisting={queue.replaceExisting}
		total={queue.summary.total}
		unassigned={queue.summary.unassigned}
		onReplaceExistingChange={(value) => (queue.replaceExisting = value)}
		onCancel={() => (queue.autoDialogOpen = false)}
		onConfirm={() => void queue.runAutoAssign()}
	/>
{/if}
