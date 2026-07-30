<script lang="ts">
	import { goto } from '$app/navigation';
	import { onDestroy, untrack } from 'svelte';
	import { Avatar } from '@skeletonlabs/skeleton-svelte';
	import Check from '@lucide/svelte/icons/check';
	import Loader from '@lucide/svelte/icons/loader';
	import Clock from '@lucide/svelte/icons/clock';
	import FileText from '@lucide/svelte/icons/file-text';
	import MessageCircle from '@lucide/svelte/icons/message-circle';
	import Plus from '@lucide/svelte/icons/plus';
	import User from '@lucide/svelte/icons/user';
	import SearchPaletteDialog from '$lib/components/SearchPaletteDialog.svelte';
	import { studentAvatarClass } from '$lib/components/avatar';
	import UserTagFilterBar from '$lib/aplus/UserTagFilterBar.svelte';
	import AplusUserTagDot from '$lib/aplus/UserTagDot.svelte';
	import type {
		ReviewDocumentSummary,
		ReviewStudent,
		ReviewStudentList
	} from '$lib/review/review-workspace';
	import { coursePreferenceScope } from '$lib/settings/preferences';
	import { saveFilterPreferences } from '$lib/settings/save-preferences';
	import { getToastState } from '$lib/stores/toast.svelte';
	import { debounced } from '$lib/utils/debounce';
	import { cn } from '$lib/utils/tailwind';
	import { initials } from '$lib/utils/name';
	import { m } from '$lib/paraglide/messages';
	import { formatDay } from '$lib/utils/date';
	import { searchReviewStudents, newestReviewDocumentId } from '$lib/review/students.remote';
	import { refreshRemoteQuery } from '$lib/query/remote-query';
	import {
		MAX_STUDENT_SEARCH_LIMIT,
		MAX_STUDENT_SEARCH_QUERY_CHARS
	} from '$lib/course/student-search';
	import { SegmentedControl } from '@skeletonlabs/skeleton-svelte';
	import {
		segmentedControlClass,
		segmentedIndicatorClass,
		segmentedItemClass,
		segmentedItemTextClass
	} from '$lib/components/segmented-control';

	let {
		data,
		courseId,
		slug,
		currentStudentId,
		documents = [],
		currentDocumentId = null,
		hasMoreDocuments = false,
		documentsLoading = false,
		documentsLoadError = false,
		onloadMoreDocuments = () => undefined,
		onclose,
		returnFocus
	}: {
		data: ReviewStudentList;
		courseId: number;
		slug: string;
		currentStudentId: string;
		documents?: ReviewDocumentSummary[];
		currentDocumentId?: string | null;
		hasMoreDocuments?: boolean;
		documentsLoading?: boolean;
		documentsLoadError?: boolean;
		onloadMoreDocuments?: () => void;
		onclose: () => void;
		returnFocus?: HTMLElement | null;
	} = $props();
	const toast = getToastState();

	let query = $state('');
	let results = $state.raw<ReviewStudent[]>(untrack(() => [...data.students]));
	let total = $state(untrack(() => data.total));
	let activeTag = $state<string | null>(untrack(() => data.activeTags[0] ?? null));
	let searching = $state(false);
	let searchError = $state(false);
	let palette = $state<ReturnType<typeof SearchPaletteDialog>>();
	let requestId = 0;
	let pane = $state<'students' | 'documents'>('students');

	const displayName = (student: ReviewStudent) =>
		student.fullName ?? student.username ?? String(student.id);
	const tagsBySlug = $derived(new Map(data.userTags.map((tag) => [tag.slug, tag])));
	const students = $derived(
		[...results].sort((a, b) => displayName(a).localeCompare(displayName(b)))
	);
	const baseFilterSlugs = $derived([...data.filters.languages, ...data.filters.tags]);

	const fallbackHref = (student: ReviewStudent) => `/${slug}/feedbacks/new?student=${student.id}`;

	async function open(student: ReviewStudent) {
		onclose();
		const documentId = await newestReviewDocumentId({ courseId, studentId: student.id }).catch(
			() => null
		);
		await goto(documentId !== null ? `/${slug}/feedbacks/${documentId}` : fallbackHref(student));
	}

	function selectAt(index: number) {
		const student = students[index];
		if (student) void open(student);
	}

	async function refresh(limit = 50, tag = activeTag) {
		const currentRequest = ++requestId;
		const q = query.trim();
		searching = true;
		searchError = false;
		try {
			const response = await refreshRemoteQuery(
				searchReviewStudents({ courseId, q, tags: tag ? [tag] : undefined, limit })
			);
			if (currentRequest !== requestId) return;
			results = response.students;
			total = response.total;
			palette?.reset();
		} catch {
			if (currentRequest === requestId) searchError = true;
		} finally {
			if (currentRequest === requestId) searching = false;
		}
	}

	const onSearchInput = debounced(
		() => void refresh(),
		() => (query.trim() ? 300 : 0)
	);

	onDestroy(() => {
		requestId += 1;
		onSearchInput.cancel();
	});

	function toggleTagFilter(tag: string) {
		const next = activeTag === tag ? null : tag;
		activeTag = next;
		void saveFilterPreferences(coursePreferenceScope('feedbacks', courseId), {
			tags: next ? [next] : []
		}).catch(() => {
			toast.error(m.toast_save_failed_title(), m.toast_save_failed_body());
		});
		void refresh(50, next);
	}

	function showAll() {
		if (total <= MAX_STUDENT_SEARCH_LIMIT) void refresh(total);
	}

	function tagNames(student: ReviewStudent): string {
		return student.tagSlugs.map((slug) => tagsBySlug.get(slug)?.name ?? slug).join(', ');
	}
</script>

{#snippet paneSwitcher()}
	<div class="border-b border-surface-300-700 px-4 py-2.5">
		<SegmentedControl
			class="w-full"
			value={pane}
			onValueChange={({ value }) => {
				if (value === 'students' || value === 'documents') pane = value;
			}}
		>
			<SegmentedControl.Control
				class={cn(segmentedControlClass, 'relative grid w-full grid-cols-2')}
			>
				<SegmentedControl.Indicator class={segmentedIndicatorClass} />
				<SegmentedControl.Item
					value="students"
					class={cn(segmentedItemClass, 'px-3 py-1.5 text-sm')}
				>
					<SegmentedControl.ItemText
						class={cn(segmentedItemTextClass, 'flex items-center gap-1.5')}
					>
						<User class="size-3.5" aria-hidden="true" />
						{m.students_title()}
					</SegmentedControl.ItemText>
					<SegmentedControl.ItemHiddenInput />
				</SegmentedControl.Item>
				<SegmentedControl.Item
					value="documents"
					class={cn(segmentedItemClass, 'px-3 py-1.5 text-sm')}
				>
					<SegmentedControl.ItemText
						class={cn(segmentedItemTextClass, 'flex items-center gap-1.5')}
					>
						<FileText class="size-3.5" aria-hidden="true" />
						{m.students_documents_title()}
					</SegmentedControl.ItemText>
					<SegmentedControl.ItemHiddenInput />
				</SegmentedControl.Item>
			</SegmentedControl.Control>
		</SegmentedControl>
	</div>
{/snippet}

{#snippet documentPane()}
	<div class="min-h-0 flex-1 overflow-y-auto p-2">
		<ul class="space-y-1">
			<li>
				<a
					href={`/${slug}/feedbacks/new?student=${currentStudentId}`}
					class="flex items-center gap-2 rounded-lg px-3 py-2.5 font-medium hover:bg-surface-200/70 dark:hover:bg-surface-800/60"
					onclick={onclose}
				>
					<Plus class="size-4" aria-hidden="true" />
					{m.students_new_document()}
				</a>
			</li>
			{#each documents as document (document.id)}
				<li>
					<a
						href={`/${slug}/feedbacks/${document.id}`}
						class={cn(
							'flex items-center gap-3 rounded-lg px-3 py-2.5',
							document.id === currentDocumentId
								? 'bg-surface-200-800 shadow-sm'
								: 'hover:bg-surface-200/70 dark:hover:bg-surface-800/60'
						)}
						onclick={onclose}
					>
						<span class="min-w-0 flex-1">
							<span class="block truncate font-medium">
								{document.title.trim() || m.students_untitled()}
							</span>
							<span class="mt-1 flex items-center gap-3 text-xs text-surface-600-400">
								{#if document.updatedAtMillis !== null}
									<span class="flex items-center gap-1">
										<Clock class="size-3" aria-hidden="true" />
										{formatDay(document.updatedAtMillis)}
									</span>
								{/if}
								<span class="flex items-center gap-1">
									<MessageCircle class="size-3" aria-hidden="true" />
									{m.code_tree_comment_count({ count: document.commentCount })}
								</span>
							</span>
						</span>
					</a>
				</li>
			{/each}
		</ul>
		{#if documentsLoadError || hasMoreDocuments}
			<button
				type="button"
				class="mt-2 flex w-full items-center justify-center gap-2 rounded-lg px-3 py-2.5 text-sm text-surface-700 hover:bg-surface-200/70 dark:hover:bg-surface-800/60"
				disabled={documentsLoading}
				onclick={onloadMoreDocuments}
			>
				{#if documentsLoading}<Loader class="size-4 animate-spin" aria-hidden="true" />{/if}
				{documentsLoadError ? m.common_retry() : m.students_load_more_documents()}
			</button>
		{/if}
	</div>
{/snippet}

<SearchPaletteDialog
	bind:this={palette}
	title={m.students_switch()}
	placeholder={m.students_search_placeholder()}
	bind:query
	items={students}
	key={(student) => student.id}
	optionIdPrefix="student-switcher-option"
	maxQueryLength={MAX_STUDENT_SEARCH_QUERY_CHARS}
	loading={searching}
	onSelect={selectAt}
	oninput={onSearchInput}
	{onclose}
	{returnFocus}
	content={pane === 'documents' ? documentPane : undefined}
	persistentHeader={paneSwitcher}
	panelClass="h-[38rem]"
>
	{#snippet header()}
		{#if pane === 'students'}
			<div class="space-y-2 border-b border-surface-300-700 px-4 py-2.5">
				<UserTagFilterBar
					id="student-switcher-tag-filter"
					tags={data.userTags}
					baseSlugs={baseFilterSlugs}
					activeSlugs={activeTag ? [activeTag] : []}
					onToggle={toggleTagFilter}
				/>
				<p class="text-xs text-surface-700">
					{m.students_showing({ shown: students.length, total })}
				</p>
			</div>
		{/if}
	{/snippet}

	{#snippet row(student, index, ctx)}
		{@const selected = String(student.id) === currentStudentId}
		<a
			{...ctx.optionAttrs(index)}
			href={fallbackHref(student)}
			onclick={(event) => {
				if (event.metaKey || event.ctrlKey || event.shiftKey) return;
				event.preventDefault();
				void open(student);
			}}
			onpointerenter={() => ctx.setActive(index)}
			class={cn(
				'flex w-full items-center gap-3 rounded-lg px-3 py-2.5 text-left',
				selected
					? 'bg-surface-200-800 shadow-sm'
					: 'hover:bg-surface-200/70 dark:hover:bg-surface-800/60',
				index === ctx.activeIndex && 'bg-surface-200/70 dark:bg-surface-800/60'
			)}
		>
			<Avatar class={cn(studentAvatarClass, 'size-10')}>
				<Avatar.Fallback>{initials(displayName(student))}</Avatar.Fallback>
			</Avatar>
			<span class="min-w-0 flex-1">
				<span class="block truncate font-medium text-surface-950 dark:text-surface-100">
					{displayName(student)}
				</span>
				{#if student.email}
					<span class="block truncate text-xs text-surface-700 dark:text-surface-400">
						{student.email}
					</span>
				{/if}
			</span>
			{#if student.tagSlugs.length > 0}
				<span class="flex shrink-0 items-center gap-1" role="img" aria-label={tagNames(student)}>
					{#each student.tagSlugs as slug (slug)}
						<AplusUserTagDot tag={tagsBySlug.get(slug)} />
					{/each}
				</span>
			{/if}
			{#if selected}
				<Check class="size-4 shrink-0 text-primary-700-300" />
			{/if}
		</a>
	{/snippet}

	{#snippet emptyState()}
		{#if searchError && !searching}
			<div
				class="flex items-center justify-between gap-3 p-4 text-sm text-error-700-300"
				role="alert"
			>
				<span>{m.students_search_failed()}</span>
				<button
					type="button"
					class="btn shrink-0 preset-tonal btn-sm"
					onclick={() => void refresh()}
				>
					{m.common_retry()}
				</button>
			</div>
		{:else if !searching}
			<div class="p-4 text-center text-sm text-surface-700" role="status">
				{m.students_switch_empty()}
			</div>
		{/if}
	{/snippet}

	{#snippet footer()}
		{#if !query.trim() && students.length < total}
			{#if total <= MAX_STUDENT_SEARCH_LIMIT}
				<div class="px-2 pb-2">
					<button
						type="button"
						onclick={showAll}
						disabled={searching}
						class="flex w-full items-center justify-center gap-2 rounded-lg px-3 py-2.5 text-sm text-surface-700 hover:bg-surface-200/70 disabled:opacity-50 dark:hover:bg-surface-800/60"
					>
						{#if searching}<Loader class="size-4 animate-spin" aria-hidden="true" />{/if}
						{m.students_show_all({ total })}
					</button>
				</div>
			{:else}
				<p class="px-4 pb-3 text-center text-sm text-surface-700 dark:text-surface-400">
					{m.students_search_more_hint()}
				</p>
			{/if}
		{/if}
	{/snippet}
</SearchPaletteDialog>
