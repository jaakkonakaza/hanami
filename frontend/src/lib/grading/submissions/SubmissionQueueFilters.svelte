<script lang="ts">
	import SearchIcon from '@lucide/svelte/icons/search';
	import { MAX_GRADING_SEARCH_CHARS } from '../grading-limits';
	import SingleSelectCombobox from '$lib/components/SingleSelectCombobox.svelte';
	import type { ConfiguredGraderView } from '$lib/course/course-configuration-models';
	import { m } from '$lib/paraglide/messages';

	type StatusFilter = 'ALL' | 'NOT_STARTED' | 'DRAFT' | 'READY' | 'SENT';

	let {
		query,
		assignee,
		status,
		staff,
		claimantIds,
		shown,
		total,
		graderName,
		onQueryChange,
		onAssigneeChange,
		onStatusChange
	}: {
		query: string;
		assignee: string;
		status: StatusFilter;
		staff: ConfiguredGraderView[];
		claimantIds: number[];
		shown: number;
		total: number;
		graderName: (userId: number) => string;
		onQueryChange: (value: string) => void;
		onAssigneeChange: (value: string) => void;
		onStatusChange: (value: StatusFilter) => void;
	} = $props();

	const assigneeOptions = $derived([
		{ value: 'all', label: m.assignments_filter_all_graders() },
		{ value: 'unassigned', label: m.assignments_unassigned() },
		...staff.map((member) => ({
			value: String(member.userId),
			label: member.fullName || member.username
		})),
		...claimantIds.map((userId) => ({
			value: String(userId),
			label: graderName(userId)
		}))
	]);
	const statusOptions = $derived([
		{ value: 'ALL', label: m.grading_filter_all() },
		{ value: 'NOT_STARTED', label: m.grading_stat_not_started() },
		{ value: 'DRAFT', label: m.grading_queue_status_draft() },
		{ value: 'READY', label: m.grading_queue_status_ready() },
		{ value: 'SENT', label: m.grading_queue_status_sent() }
	]);
</script>

<div class="space-y-2">
	<div class="grid gap-2 lg:grid-cols-[minmax(0,1fr)_13rem_13rem]">
		<label class="relative">
			<span class="sr-only">{m.assignments_search()}</span>
			<SearchIcon
				class="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-surface-500"
			/>
			<input
				value={query}
				oninput={(event) => onQueryChange(event.currentTarget.value)}
				maxlength={MAX_GRADING_SEARCH_CHARS}
				type="search"
				placeholder={m.assignments_search()}
				class="input h-9 bg-surface-50-950 py-2 pr-3 pl-9 text-sm"
			/>
		</label>
		<SingleSelectCombobox
			label={m.assignments_filter_assignee()}
			labelHidden
			placeholder={m.assignments_filter_all_graders()}
			options={assigneeOptions}
			value={assignee}
			onchange={onAssigneeChange}
			compact
		/>
		<SingleSelectCombobox
			label={m.grading_filter_status()}
			labelHidden
			placeholder={m.grading_filter_all()}
			options={statusOptions}
			value={status}
			onchange={(value) => onStatusChange(value as StatusFilter)}
			compact
			readonlyInput
		/>
	</div>

	<div class="text-xs text-surface-600-400">
		{m.assignments_results({ shown, total })}
	</div>
</div>
