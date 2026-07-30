<script lang="ts">
	import ChevronRightIcon from '@lucide/svelte/icons/chevron-right';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import SearchIcon from '@lucide/svelte/icons/search';
	import { MAX_GRADING_SEARCH_CHARS } from './grading-limits';
	import EmptyState from '$lib/components/EmptyState.svelte';
	import LanguageChips from './LanguageChips.svelte';
	import StatusPill from './StatusPill.svelte';
	import type { AssignmentOverviewPage, AssignmentOverviewStatus } from './overview';
	import { m } from '$lib/paraglide/messages';
	import {
		coursePreferenceScope,
		EMPTY_USER_PREFERENCES,
		filterPreference,
		type UserPreferences
	} from '$lib/settings/preferences';
	import { saveFilterPreferences } from '$lib/settings/save-preferences';
	import { getToastState } from '$lib/stores/toast.svelte';
	import { onMount, untrack } from 'svelte';
	import { SvelteMap } from 'svelte/reactivity';
	import {
		AssignmentOverviewController,
		type AssignmentOverviewLoader
	} from './assignment-overview-controller.svelte';

	let {
		courseId,
		slug,
		initial,
		loadPage,
		preferences
	}: {
		courseId: number;
		slug: string;
		initial: AssignmentOverviewPage;
		loadPage: AssignmentOverviewLoader;
		preferences?: UserPreferences;
	} = $props();

	const toast = getToastState();
	const statusValues = ['ALL', 'NOT_STARTED', 'DRAFT', 'READY', 'SENT'] as const;
	const filterScope = coursePreferenceScope(
		'grading',
		untrack(() => courseId)
	);
	const initialPreferences = untrack(() => preferences);
	const persist = initialPreferences !== undefined;
	const initialStatus = filterPreference(
		initialPreferences ?? EMPTY_USER_PREFERENCES,
		filterScope,
		'status',
		statusValues,
		'ALL'
	);
	const controller = new AssignmentOverviewController(
		untrack(() => initial),
		{
			courseId: untrack(() => courseId),
			status: initialStatus,
			loadPage: untrack(() => loadPage)
		}
	);
	const groups = $derived.by(() => {
		const grouped = new SvelteMap<number, typeof controller.assignments>();
		for (const entry of controller.assignments) {
			const entries = grouped.get(entry.exerciseId) ?? [];
			entries.push(entry);
			grouped.set(entry.exerciseId, entries);
		}
		return [...grouped.entries()].map(([exerciseId, entries]) => ({
			exerciseId,
			title: entries[0]?.exerciseTitle ?? `#${exerciseId}`,
			entries
		}));
	});

	onMount(() => {
		void controller.initialize();
		return () => controller.dispose();
	});

	function setStatus(value: string) {
		if (!statusValues.includes(value as AssignmentOverviewStatus)) return;
		const status = value as AssignmentOverviewStatus;
		controller.setStatus(status);
		if (!persist) return;
		void saveFilterPreferences(filterScope, { status }).catch(() => {
			toast.error(m.toast_save_failed_title(), m.toast_save_failed_body());
		});
	}
</script>

<div class="mx-auto w-full max-w-6xl space-y-8 p-4 md:p-8">
	<div class="flex flex-col gap-1">
		<h2 class="text-2xl font-semibold dark:text-surface-100">{m.grading_ta_queue_title()}</h2>
		<p class="text-sm text-surface-600-400">
			{m.grading_ta_queue_count({ count: controller.total })}
		</p>
	</div>
	<div class="grid gap-2 sm:grid-cols-[minmax(0,1fr)_12rem]">
		<label class="relative">
			<span class="sr-only">{m.grading_ta_queue_search()}</span>
			<SearchIcon
				class="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-surface-500"
			/>
			<input
				value={controller.query}
				oninput={(event) => controller.setQuery(event.currentTarget.value)}
				maxlength={MAX_GRADING_SEARCH_CHARS}
				type="search"
				placeholder={m.grading_ta_queue_search()}
				class="input bg-surface-50-950 py-2 pr-3 pl-9 text-sm"
			/>
		</label>
		<label>
			<span class="sr-only">{m.grading_filter_status()}</span>
			<select
				value={controller.status}
				onchange={(event) => setStatus(event.currentTarget.value)}
				class="input bg-surface-50-950 px-3 py-2 text-sm"
			>
				<option value="ALL">{m.grading_filter_all()}</option>
				<option value="NOT_STARTED">{m.grading_stat_not_started()}</option>
				<option value="DRAFT">{m.grading_queue_status_draft()}</option>
				<option value="READY">{m.grading_queue_status_ready()}</option>
				<option value="SENT">{m.grading_queue_status_sent()}</option>
			</select>
		</label>
	</div>
	{#if controller.queryFailed}
		<div class="flex flex-col items-center gap-2 py-8 text-sm">
			<p class="text-error-700 dark:text-error-400">{m.assignments_load_error()}</p>
			<button
				type="button"
				onclick={() => void controller.reload()}
				class="btn preset-outlined-surface-300-700 btn-sm"
			>
				{m.common_retry()}
			</button>
		</div>
	{:else if controller.queryLoading}
		<div class="flex items-center justify-center gap-2 py-10 text-sm text-surface-600-400">
			<LoaderIcon class="size-4 animate-spin" aria-hidden="true" />
			<span>{m.assignments_loading()}</span>
		</div>
	{:else if groups.length === 0}
		<EmptyState body={m.grading_no_matching()} />
	{:else}
		{#each groups as group (group.exerciseId)}
			<section class="space-y-2">
				<h3 class="text-lg font-semibold dark:text-surface-100">{group.title}</h3>
				<ul
					class="divide-y divide-surface-300 overflow-hidden rounded-xl border border-surface-300-700 dark:divide-surface-50/5"
				>
					{#each group.entries as entry (entry.studentId)}
						<li>
							<a
								href={`/${slug}/grading/${group.exerciseId}?student=${entry.studentId}`}
								class="flex items-center gap-3 px-4 py-3 text-sm hover:bg-surface-100-900"
							>
								<span class="min-w-0 flex-1 truncate font-medium dark:text-surface-100"
									>{entry.fullName ?? entry.studentId}</span
								>
								<LanguageChips languages={entry.languageTags} variant="overview" />
								{#if entry.assessmentStatus === null}
									<span
										class="shrink-0 rounded-full bg-surface-200-800 px-2 py-0.5 text-[10px] text-surface-700-300"
										>{m.grading_stat_not_started()}</span
									>
								{:else}
									<StatusPill status={entry.assessmentStatus} variant="overview" />
								{/if}
								<ChevronRightIcon class="size-4 shrink-0 text-surface-500" />
							</a>
						</li>
					{/each}
				</ul>
			</section>
		{/each}
	{/if}
	{#if controller.nextCursor !== null || controller.loadMoreFailed}
		<div class="flex justify-center">
			<button
				type="button"
				onclick={() => void controller.loadMore()}
				disabled={controller.loadingMore}
				class="btn preset-outlined-surface-300-700 btn-sm disabled:opacity-60"
			>
				{controller.loadMoreFailed ? m.common_retry() : m.assignments_show_more()}
			</button>
		</div>
	{/if}
</div>
