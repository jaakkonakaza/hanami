<script lang="ts">
	import { goto } from '$app/navigation';
	import CalendarIcon from '@lucide/svelte/icons/calendar';
	import CalendarClockIcon from '@lucide/svelte/icons/calendar-clock';
	import FileQuestionIcon from '@lucide/svelte/icons/file-question';
	import FilesIcon from '@lucide/svelte/icons/files';
	import LinkIcon from '@lucide/svelte/icons/link';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import MessageCircleIcon from '@lucide/svelte/icons/message-circle';
	import MessageSquareTextIcon from '@lucide/svelte/icons/message-square-text';
	import PlusIcon from '@lucide/svelte/icons/plus';
	import SearchIcon from '@lucide/svelte/icons/search';
	import TrashIcon from '@lucide/svelte/icons/trash-2';
	import UserIcon from '@lucide/svelte/icons/user';
	import { Avatar } from '@skeletonlabs/skeleton-svelte';
	import { rebaseAplusUrl } from '$lib/aplus/url';
	import ConfirmDialog from '$lib/components/ConfirmDialog.svelte';
	import EmptyState from '$lib/components/EmptyState.svelte';
	import TableHeader from '$lib/components/TableHeader.svelte';
	import TableHeaderSpacer from '$lib/components/TableHeaderSpacer.svelte';
	import { studentAvatarClass } from '$lib/components/avatar';
	import CodeQuestionActionsMenu from './CodeQuestionActionsMenu.svelte';
	import { deleteCodeQuestion, loadCodeQuestionPage } from './code-questions.remote';
	import { CODE_QUESTION_MAX_SEARCH_CHARS } from './constants';
	import type { CodeQuestionList, CodeQuestionSummary } from './model';
	import type { Course } from '$lib/course/model/course';
	import { m } from '$lib/paraglide/messages';
	import { formatDay } from '$lib/utils/date';
	import { debounced } from '$lib/utils/debounce';
	import { initials } from '$lib/utils/name';
	import { btnPrimary, cn } from '$lib/utils/tailwind';
	import { getOptionalToastState } from '$lib/stores/toast.svelte';
	import { onDestroy, tick } from 'svelte';
	import type { CodeQuestionSortDirection, CodeQuestionSortKey } from './code-question-sort';

	let {
		course,
		list,
		aplusUrl = ''
	}: {
		course: Course;
		list: CodeQuestionList;
		aplusUrl?: string;
	} = $props();

	let items = $derived([...list.items]);
	let deleting = $state<CodeQuestionSummary | null>(null);
	let deleteBusy = $state(false);
	let deleteTrigger = $state<HTMLButtonElement | null>(null);
	let listHeading = $state<HTMLHeadingElement | null>(null);
	let nextCursor = $derived(list.nextCursor);
	let loadingMore = $state(false);
	let sorting = $state(false);
	let searchQuery = $state('');
	let appliedSearch = $state('');
	let searching = $state(false);
	let sortKey = $state<CodeQuestionSortKey>('expires');
	let sortDirection = $state<CodeQuestionSortDirection>('asc');
	let activeSortKey = $state<CodeQuestionSortKey>('expires');
	let sortRequest = 0;
	const toast = getOptionalToastState();
	const scheduleSearch = debounced(
		(value: string) => void search(value),
		(value: string) => (value.trim() ? 300 : 0)
	);

	onDestroy(() => {
		sortRequest += 1;
		scheduleSearch.cancel();
	});

	const staff = $derived(course.role !== 'STUDENT');
	function href(item: CodeQuestionSummary): string {
		return `/${course.slug}/code-questions/${item.id}`;
	}

	function participantHref(item: CodeQuestionSummary): string {
		return item.participantPageUrl ? rebaseAplusUrl(aplusUrl, item.participantPageUrl) : '';
	}

	function studentLabel(item: CodeQuestionSummary): string {
		return item.studentName || item.studentUsername || `A+ ${item.studentUserId}`;
	}

	function openRow(event: MouseEvent, item: CodeQuestionSummary): void {
		if ((event.target as Element).closest('a, button, input, select, textarea')) return;
		void goto(href(item));
	}

	async function toggleSort(key: CodeQuestionSortKey): Promise<void> {
		if (loadingMore) return;
		scheduleSearch.cancel();
		searching = false;
		activeSortKey = key;
		const previousKey = sortKey;
		const previousDirection = sortDirection;
		const direction =
			sortKey === key
				? sortDirection === 'asc'
					? 'desc'
					: 'asc'
				: key === 'question' || key === 'expires'
					? 'asc'
					: 'desc';
		sortKey = key;
		sortDirection = direction;
		const request = ++sortRequest;
		sorting = true;
		try {
			const page = await loadCodeQuestionPage({
				courseId: course.id,
				...(searchQuery.trim() ? { search: searchQuery.trim() } : {}),
				sort: key,
				direction
			});
			if (request !== sortRequest) return;
			items = page.items;
			nextCursor = page.nextCursor;
			appliedSearch = searchQuery.trim();
		} catch {
			if (request === sortRequest) {
				sortKey = previousKey;
				sortDirection = previousDirection;
				searchQuery = appliedSearch;
				toast?.error(m.code_questions_load_more_failed());
			}
		} finally {
			if (request === sortRequest) sorting = false;
		}
	}

	function updateSearch(value: string): void {
		searchQuery = value;
		searching = true;
		sorting = false;
		sortRequest += 1;
		scheduleSearch(value);
	}

	async function search(value: string): Promise<void> {
		const normalized = value.trim();
		if (normalized !== searchQuery.trim()) return;
		const request = ++sortRequest;
		searching = true;
		try {
			const page = await loadCodeQuestionPage({
				courseId: course.id,
				...(normalized ? { search: normalized } : {}),
				sort: sortKey,
				direction: sortDirection
			});
			if (request !== sortRequest) return;
			items = page.items;
			nextCursor = page.nextCursor;
			appliedSearch = normalized;
		} catch {
			if (request === sortRequest) {
				searchQuery = appliedSearch;
				toast?.error(m.code_questions_search_failed());
			}
		} finally {
			if (request === sortRequest) searching = false;
		}
	}

	async function copy(item: CodeQuestionSummary): Promise<void> {
		try {
			await navigator.clipboard.writeText(new URL(href(item), location.origin).toString());
			toast?.success(m.code_questions_copied());
		} catch {
			toast?.error(m.code_questions_copy_failed());
		}
	}

	async function confirmDelete(): Promise<void> {
		if (!deleting || deleteBusy) return;
		const requestId = deleting.id;
		deleteBusy = true;
		try {
			const result = await deleteCodeQuestion({
				courseId: course.id,
				requestId,
				expectedUpdatedAtMillis: deleting.updatedAtMillis
			});
			if (result.status === 'conflict') {
				toast?.error(
					m.revision_conflict_title(),
					result.reason === 'course'
						? m.code_questions_course_changed()
						: m.code_questions_request_changed()
				);
				return;
			}
			deleteBusy = false;
			deleting = null;
			await tick();
			items = items.filter((item) => item.id !== requestId);
			await tick();
			listHeading?.focus();
		} catch {
			toast?.error(m.code_questions_delete_failed());
		} finally {
			deleteBusy = false;
		}
	}

	function openDelete(item: CodeQuestionSummary, trigger: HTMLButtonElement): void {
		deleteTrigger = trigger;
		deleting = item;
	}

	async function loadMore(): Promise<void> {
		if (!nextCursor || loadingMore || sorting || searching) return;
		const request = sortRequest;
		const cursor = nextCursor;
		const key = sortKey;
		const direction = sortDirection;
		loadingMore = true;
		try {
			const page = await loadCodeQuestionPage({
				courseId: course.id,
				cursor,
				...(searchQuery.trim() ? { search: searchQuery.trim() } : {}),
				sort: key,
				direction
			});
			if (request !== sortRequest) return;
			items = [...items, ...page.items];
			nextCursor = page.nextCursor;
		} catch {
			if (request === sortRequest) toast?.error(m.code_questions_load_more_failed());
		} finally {
			loadingMore = false;
		}
	}
</script>

<div
	class={cn('mx-auto w-full space-y-4', staff ? 'max-w-6xl p-4 md:p-8' : 'max-w-4xl p-6 md:p-10')}
>
	<h2
		class="sr-only outline-none"
		tabindex="-1"
		{@attach (node) => {
			listHeading = node;
			return () => {
				if (listHeading === node) listHeading = null;
			};
		}}
	>
		{m.code_questions_title()}
	</h2>
	{#if !staff}
		<div class="flex justify-end">
			<a
				class={btnPrimary}
				href={`/${course.slug}/code-questions/new`}
				aria-label={m.code_questions_new()}
			>
				<PlusIcon class="size-4" />
				<span class="hidden min-[480px]:inline">{m.code_questions_new()}</span>
			</a>
		</div>
	{/if}

	{#if staff}
		<label class="relative block">
			<span class="sr-only">{m.code_questions_search()}</span>
			{#if searching}
				<LoaderIcon
					class="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 animate-spin text-surface-500"
				/>
			{:else}
				<SearchIcon
					class="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-surface-500"
				/>
			{/if}
			<input
				value={searchQuery}
				oninput={(event) => updateSearch(event.currentTarget.value)}
				maxlength={CODE_QUESTION_MAX_SEARCH_CHARS}
				type="search"
				placeholder={m.code_questions_search()}
				class="input bg-surface-50-950 py-2 pr-3 pl-9 text-sm"
			/>
		</label>
	{/if}

	{#if items.length === 0}
		{#if staff && searchQuery.trim()}
			<EmptyState body={m.code_questions_search_empty()} />
		{:else}
			<EmptyState
				title={m.code_questions_empty_title()}
				body={staff ? m.code_questions_empty_staff() : m.code_questions_empty_student()}
			/>
		{/if}
	{:else if staff}
		<div class="overflow-clip rounded-xl border border-surface-300-700 bg-surface-50-950">
			<table class="hidden w-full table-fixed text-left text-sm md:[display:table]">
				<colgroup>
					<col class="w-16 lg:w-32" />
					<col />
					<col class="w-14 lg:w-20" />
					<col class="w-14 lg:w-28" />
					<col class="w-24" />
					<col class="w-28" />
					<col class="w-14" />
				</colgroup>
				<thead class="sticky top-0 z-10">
					<TableHeaderSpacer colspan={7} class="h-2" />
					<tr>
						<TableHeader
							label={m.code_questions_student()}
							labelVisibility="desktop"
							align="left"
							class="rounded-tl-xl"
							contentClass="justify-center px-1 lg:justify-start lg:px-4"
						>
							{#snippet icon(iconClass)}
								<UserIcon class={iconClass} aria-hidden="true" />
							{/snippet}
						</TableHeader>
						{@render sortHeader(
							'question',
							m.code_questions_question(),
							MessageSquareTextIcon,
							'left',
							'',
							'px-4'
						)}
						{@render sortHeader(
							'files',
							m.code_questions_files(),
							FilesIcon,
							'left',
							'',
							'relative justify-center px-1',
							'desktop',
							'absolute right-1'
						)}
						{@render sortHeader(
							'questions',
							m.code_questions_questions(),
							MessageCircleIcon,
							'left',
							'',
							'relative justify-center px-1',
							'desktop',
							'absolute right-1'
						)}
						<TableHeader
							label={m.code_questions_created()}
							align="left"
							compact
							contentClass="px-2.5"
						>
							{#snippet icon(iconClass)}
								<CalendarIcon class={iconClass} aria-hidden="true" />
							{/snippet}
						</TableHeader>
						{@render sortHeader('expires', m.code_questions_expires(), CalendarClockIcon, 'left')}
						<TableHeader
							label={m.common_actions()}
							labelVisibility="never"
							align="left"
							compact
							class="rounded-tr-xl"
							contentClass="justify-center px-1"
						/>
					</tr>
				</thead>
				<tbody class="divide-y divide-surface-200-800">
					{#each items as item (item.id)}
						<tr
							class="group cursor-pointer text-surface-900-100 hover:bg-surface-100-900"
							onclick={(event) => openRow(event, item)}
						>
							<td class="px-2 py-3 lg:px-4">
								<div class="flex min-w-0 items-center justify-center gap-2 lg:justify-start">
									<Avatar class={cn(studentAvatarClass, 'size-10 lg:hidden')}>
										<Avatar.Fallback>{initials(studentLabel(item))}</Avatar.Fallback>
									</Avatar>
									<span class="hidden truncate lg:block">{studentLabel(item)}</span>
								</div>
							</td>
							<td class="px-4 py-3">
								<a class="hover:text-primary-600 hover:underline" href={href(item)}>
									{item.title}
								</a>
								<div class="truncate text-xs text-surface-600-400 lg:hidden">
									{studentLabel(item)}
								</div>
							</td>
							<td class="px-1 py-3 text-center font-display tabular-nums">{item.fileCount}</td>
							<td class="px-1 py-3 text-center font-display tabular-nums">
								{item.questionCount}
							</td>
							<td class="px-2.5 py-3 whitespace-nowrap">{formatDay(item.createdAtMillis)}</td>
							<td class="px-4 py-3 whitespace-nowrap">{formatDay(item.expiresAtMillis)}</td>
							<td class="px-1 py-2">
								<div class="flex justify-center">
									<CodeQuestionActionsMenu
										aplusHref={participantHref(item)}
										oncopy={() => void copy(item)}
										ondelete={(trigger) => openDelete(item, trigger)}
									/>
								</div>
							</td>
						</tr>
					{/each}
				</tbody>
			</table>
			<ul class="divide-y divide-surface-200-800 md:hidden">
				{#each items as item (item.id)}
					<li class="relative p-4">
						<a class="block space-y-3 pr-12" href={href(item)}>
							<div class="min-w-0">
								<p class="text-sm text-surface-700-300">
									{studentLabel(item)}
								</p>
								<h2 class="mt-1 text-surface-950-50">{item.title}</h2>
							</div>
							<dl class="grid grid-cols-2 gap-x-4 gap-y-2 text-sm">
								<div>
									<dt class="text-xs text-surface-600-400">{m.code_questions_files()}</dt>
									<dd class="font-display">{item.fileCount}</dd>
								</div>
								<div>
									<dt class="text-xs text-surface-600-400">{m.code_questions_questions()}</dt>
									<dd class="font-display">{item.questionCount}</dd>
								</div>
								<div>
									<dt class="text-xs text-surface-600-400">{m.code_questions_created()}</dt>
									<dd>{formatDay(item.createdAtMillis)}</dd>
								</div>
								<div>
									<dt class="text-xs text-surface-600-400">{m.code_questions_expires()}</dt>
									<dd>{formatDay(item.expiresAtMillis)}</dd>
								</div>
							</dl>
						</a>
						<div class="absolute top-2 right-2">
							<CodeQuestionActionsMenu
								aplusHref={participantHref(item)}
								oncopy={() => void copy(item)}
								ondelete={(trigger) => openDelete(item, trigger)}
							/>
						</div>
					</li>
				{/each}
			</ul>
		</div>
		{#if nextCursor}
			<div class="flex justify-center">
				<button
					class="btn preset-tonal"
					type="button"
					disabled={loadingMore || sorting || searching}
					onclick={() => void loadMore()}
				>
					{#if loadingMore}<LoaderIcon class="size-4 animate-spin" />{/if}
					{m.code_questions_load_more()}
				</button>
			</div>
		{/if}
	{:else}
		<ul class="grid gap-3 sm:grid-cols-2">
			{#each items as item (item.id)}
				<li class="rounded-lg border border-surface-300-700 bg-surface-50-950 p-4 shadow-sm">
					<a class="block space-y-3" href={href(item)}>
						<div class="flex items-start justify-between gap-3">
							<div>
								<h2 class="text-surface-950-50">{item.title}</h2>
								<p class="text-xs text-surface-600-400">
									{m.code_questions_expires()}: {formatDay(item.expiresAtMillis)}
								</p>
							</div>
							<FileQuestionIcon class="size-5 shrink-0 text-primary-500" />
						</div>
						<p class="font-display text-sm text-surface-700-300">
							{m.code_questions_counts({
								files: item.fileCount,
								questions: item.questionCount
							})}
						</p>
					</a>
					<div class="mt-3 flex justify-end gap-2 border-t border-surface-200-800 pt-3">
						<button
							class="btn preset-tonal"
							type="button"
							aria-label={m.code_questions_copy()}
							title={m.code_questions_copy()}
							onclick={() => void copy(item)}
						>
							<LinkIcon class="size-4" />
							<span class="hidden min-[480px]:inline">{m.code_questions_copy()}</span>
						</button>
						<button
							class="btn preset-tonal-error"
							type="button"
							aria-label={m.common_delete()}
							title={m.common_delete()}
							onclick={(event) => openDelete(item, event.currentTarget)}
						>
							<TrashIcon class="size-4" />
							<span class="hidden min-[480px]:inline">{m.common_delete()}</span>
						</button>
					</div>
				</li>
			{/each}
		</ul>
	{/if}
</div>

{#if deleting}
	<ConfirmDialog
		title={m.code_questions_delete_title()}
		description={m.code_questions_delete_body()}
		confirmLabel={m.code_questions_delete_confirm()}
		danger
		busy={deleteBusy}
		returnFocus={deleteTrigger}
		onconfirm={() => void confirmDelete()}
		onclose={() => {
			if (!deleteBusy) deleting = null;
		}}
	/>
{/if}

{#snippet sortHeader(
	key: CodeQuestionSortKey,
	label: string,
	Icon: typeof UserIcon,
	align: 'left' | 'right',
	cellClass = '',
	contentClass = 'px-2.5',
	labelVisibility: 'always' | 'desktop' | 'never' = 'always',
	indicatorClass = ''
)}
	<TableHeader
		{label}
		direction={sortKey === key ? sortDirection : null}
		active={activeSortKey === key}
		onsort={() => void toggleSort(key)}
		onactive={() => (activeSortKey = key)}
		{align}
		{labelVisibility}
		class={cellClass}
		{contentClass}
		{indicatorClass}
		compact
		disabled={sorting || loadingMore}
	>
		{#snippet icon(iconClass)}<Icon class={iconClass} aria-hidden="true" />{/snippet}
	</TableHeader>
{/snippet}
