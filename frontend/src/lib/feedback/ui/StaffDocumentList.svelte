<script lang="ts">
	import Check from '@lucide/svelte/icons/check';
	import Clock from '@lucide/svelte/icons/clock';
	import FileText from '@lucide/svelte/icons/file-text';
	import MessageCircle from '@lucide/svelte/icons/message-circle';
	import Loader from '@lucide/svelte/icons/loader';
	import Plus from '@lucide/svelte/icons/plus';
	import Trash2 from '@lucide/svelte/icons/trash-2';
	import User from '@lucide/svelte/icons/user';
	import { Avatar } from '@skeletonlabs/skeleton-svelte';
	import AppTooltip from '$lib/components/AppTooltip.svelte';
	import TableHeader from '$lib/components/TableHeader.svelte';
	import TableHeaderSpacer from '$lib/components/TableHeaderSpacer.svelte';
	import { studentAvatarClass } from '$lib/components/avatar';
	import type {
		StaffFeedbackDocument,
		StaffFeedbackSortKey,
		StaffFeedbackStudent
	} from '$lib/feedback/model/staff-feedbacks';
	import { formatStaffFeedbackDate } from '$lib/feedback/model/staff-feedbacks';
	import { m } from '$lib/paraglide/messages';
	import { initials } from '$lib/utils/name';
	import { cn } from '$lib/utils/tailwind';
	import { onDestroy } from 'svelte';
	import { nearestScroller, scrollViewportRect } from '$lib/utils/scroll';

	let {
		documents,
		selectedStudent,
		sortKey,
		sortDirection,
		loading,
		hasMore,
		hasLoadError,
		basePath,
		onopen,
		oncreate,
		onselectStudent,
		onfocusStudents,
		onfocusSearch,
		ondelete,
		onsort,
		onloadMore,
		onretry
	}: {
		documents: StaffFeedbackDocument[];
		selectedStudent: StaffFeedbackStudent | null;
		sortKey: StaffFeedbackSortKey;
		sortDirection: 'asc' | 'desc';
		loading: boolean;
		hasMore: boolean;
		hasLoadError: boolean;
		basePath: string;
		onopen: (document: StaffFeedbackDocument) => void;
		oncreate: (student: StaffFeedbackStudent) => void;
		onselectStudent: (student: StaffFeedbackStudent) => void;
		onfocusStudents: (student: StaffFeedbackStudent) => void;
		onfocusSearch: () => void;
		ondelete: (document: StaffFeedbackDocument, trigger: HTMLButtonElement) => void;
		onsort: (key: StaffFeedbackSortKey) => void;
		onloadMore: () => void;
		onretry: () => void;
	} = $props();

	let activeSortKey = $state<StaffFeedbackSortKey>('modified');
	let activeDocumentRowKeyId = $state<string | null>(null);
	let rowRing = $state<{ top: number; height: number } | null>(null);
	let focusFrame = 0;
	onDestroy(() => {
		if (focusFrame) cancelAnimationFrame(focusFrame);
	});

	const rowKeys = $derived([
		...documents.map((document) => `doc-${document.id}`),
		...(selectedStudent ? ['create'] : [])
	]);
	const activeRowKey = $derived(
		activeDocumentRowKeyId && rowKeys.includes(activeDocumentRowKeyId)
			? activeDocumentRowKeyId
			: (rowKeys[0] ?? null)
	);

	function toggleSort(key: StaffFeedbackSortKey) {
		activeSortKey = key;
		onsort(key);
	}

	function openRow(event: MouseEvent, document: StaffFeedbackDocument) {
		if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey || event.button !== 0)
			return;
		onopen(document);
	}

	function updateRowRing(event: FocusEvent) {
		const target = event.target as HTMLElement;
		if (!target.matches('a[data-document-row-key]:focus-visible')) {
			rowRing = null;
			return;
		}
		const row = target.closest('tr');
		const table = row?.closest('table');
		rowRing =
			row && table ? { top: table.offsetTop + row.offsetTop, height: row.offsetHeight } : null;
	}

	function focusRowNow(key: string): boolean {
		const target = document.querySelector<HTMLElement>(
			`[data-document-row-key="${CSS.escape(key)}"]`
		);
		if (!target) return false;
		target.focus({ preventScroll: true });
		const row = target.closest('tr') ?? target;
		const rect = row.getBoundingClientRect();
		const header = row.closest('table')?.querySelector('thead');
		const footer = document.querySelector('[data-table-footer]');
		const top = header?.getBoundingClientRect().bottom ?? 0;
		const region = nearestScroller(row);
		const bottom = footer?.getBoundingClientRect().top ?? scrollViewportRect(row).bottom;
		if (rect.top < top) region?.scrollBy(0, rect.top - top);
		else if (rect.bottom > bottom) region?.scrollBy(0, rect.bottom - bottom);
		return true;
	}

	function focusRow(key: string) {
		activeDocumentRowKeyId = key;
		cancelAnimationFrame(focusFrame);
		if (!focusRowNow(key)) {
			focusFrame = requestAnimationFrame(() => {
				focusFrame = 0;
				focusRowNow(key);
			});
		}
	}

	export function focusFirstRow() {
		const key = activeRowKey;
		if (key) focusRow(key);
	}

	function handleRowKeydown(event: KeyboardEvent, currentKey: string) {
		const currentIndex = rowKeys.indexOf(currentKey);
		if (currentIndex === -1) return;
		if (event.key === 'ArrowLeft' && selectedStudent) {
			event.preventDefault();
			onfocusStudents(selectedStudent);
		} else if (event.key === 'ArrowDown') {
			event.preventDefault();
			focusRow(rowKeys[Math.min(currentIndex + 1, rowKeys.length - 1)]);
		} else if (event.key === 'ArrowUp') {
			event.preventDefault();
			focusRow(rowKeys[Math.max(currentIndex - 1, 0)]);
		} else if (event.key === 'Home') {
			event.preventDefault();
			focusRow(rowKeys[0]);
		} else if (event.key === 'End') {
			event.preventDefault();
			focusRow(rowKeys[rowKeys.length - 1]);
		}
	}
</script>

<div
	class="relative"
	aria-busy={loading}
	onfocusin={updateRowRing}
	onfocusout={() => (rowRing = null)}
>
	{#if rowRing}
		<div
			class="pointer-events-none absolute inset-x-0 z-10 rounded-lg inset-ring-2 inset-ring-focus-ring"
			style="top: {rowRing.top}px; height: {rowRing.height}px"
		></div>
	{/if}
	<table class="w-full border-separate border-spacing-0">
		<thead class="sticky top-0 z-10">
			<TableHeaderSpacer colspan={selectedStudent ? 3 : 4} />
			<tr class="hover:bg-transparent">
				{#if !selectedStudent}
					<TableHeader
						label={m.students_table_student()}
						labelVisibility="desktop"
						class="rounded-tl-lg"
						contentClass="gap-1 px-2 lg:gap-1.5 lg:px-4 max-lg:pl-4"
					>
						{#snippet icon(iconClass)}
							<User class={iconClass} aria-hidden="true" />
						{/snippet}
					</TableHeader>
				{/if}
				{@render sortHeader(
					'title',
					m.students_table_title(),
					'left',
					m.students_table_title(),
					'always',
					selectedStudent ? 'rounded-tl-lg' : ''
				)}
				{@render sortHeader(
					'modified',
					m.students_table_modified(),
					'left',
					m.students_table_last_modified()
				)}
				{@render sortHeader(
					'comments',
					m.students_table_comments(),
					'right',
					m.students_table_comments(),
					'never',
					'rounded-tr-lg'
				)}
			</tr>
		</thead>
		<tbody
			class="[&>tr+tr>td]:relative [&>tr+tr>td]:after:absolute [&>tr+tr>td]:after:inset-x-0 [&>tr+tr>td]:after:top-0 [&>tr+tr>td]:after:h-px [&>tr+tr>td]:after:bg-surface-300-700 [&>tr+tr>td:first-child]:after:left-2 [&>tr+tr>td:last-child]:after:right-2 [&>tr>td:first-child]:rounded-l-lg [&>tr>td:last-child]:rounded-r-lg"
		>
			{#each documents as feedbackDocument (feedbackDocument.id)}
				{@const student = feedbackDocument.student}
				{@const rowKey = `doc-${feedbackDocument.id}`}
				<tr onclick={(event) => openRow(event, feedbackDocument)} class="group cursor-pointer">
					{#if !selectedStudent}
						<td
							class="px-2 py-3 group-focus-within:bg-surface-100-900 group-hover:bg-surface-100-900 lg:px-4"
						>
							<div class="flex max-w-44 min-w-0 items-center gap-1.5 lg:gap-2">
								<Avatar class={cn(studentAvatarClass, 'size-10')}
									><Avatar.Fallback>{initials(student.name)}</Avatar.Fallback></Avatar
								>
								<button
									type="button"
									onclick={(event) => {
										event.stopPropagation();
										onselectStudent(student);
									}}
									tabindex={-1}
									class="hidden min-w-0 truncate text-surface-800 hover:text-surface-900 hover:underline lg:block dark:text-surface-400 dark:hover:text-surface-200"
									>{student.name}</button
								>
							</div>
						</td>
					{/if}
					<td
						class="w-full max-w-0 px-2 py-3 font-medium group-focus-within:bg-surface-100-900 group-hover:bg-surface-100-900 lg:px-4 dark:text-surface-100"
					>
						<div class="flex min-w-0 items-center gap-2">
							<div class="min-w-0 flex-1">
								<a
									href={`${basePath}/${feedbackDocument.docId}`}
									data-document-row-key={rowKey}
									tabindex={activeRowKey === rowKey ? 0 : -1}
									onclick={(event) => event.stopPropagation()}
									onfocus={() => (activeDocumentRowKeyId = rowKey)}
									onkeydown={(event) => handleRowKeydown(event, rowKey)}
									class="block truncate focus-visible:outline-none">{feedbackDocument.title}</a
								>
								{#if !selectedStudent}<div
										class="truncate text-xs font-normal text-surface-700 lg:hidden dark:text-surface-400"
									>
										{student.name}
									</div>{/if}
							</div>
							{#if feedbackDocument.sharedWithStudent}
								<AppTooltip text={m.students_shared_hint()}>
									{#snippet trigger(attributes)}
										<span
											{...attributes}
											class="inline-flex shrink-0 items-center gap-1 rounded-full bg-success-100 px-2 py-0.5 text-xs font-medium text-success-900 dark:bg-success-950 dark:text-success-300"
											><Check class="size-3" aria-hidden="true" />{m.students_shared_badge()}</span
										>
									{/snippet}
								</AppTooltip>
							{/if}
						</div>
					</td>
					<td
						class="px-2 py-3 font-display text-xs whitespace-nowrap text-surface-700 group-focus-within:bg-surface-100 group-hover:bg-surface-100 lg:px-4 dark:text-surface-400 dark:group-focus-within:bg-surface-900 dark:group-hover:bg-surface-900"
						>{formatStaffFeedbackDate(feedbackDocument.lastModifiedISO)}</td
					>
					<td
						class="px-2 py-3 text-right group-focus-within:bg-surface-100-900 group-hover:bg-surface-100-900 lg:px-4"
					>
						<div class="flex items-center justify-end gap-1">
							<AppTooltip text={m.students_delete_document()}>
								{#snippet trigger(attributes)}
									<button
										{...attributes}
										type="button"
										onclick={(event) => {
											attributes.onclick?.(event);
											event.stopPropagation();
											ondelete(feedbackDocument, event.currentTarget);
										}}
										aria-label={m.students_delete_document()}
										class="flex size-7 shrink-0 items-center justify-center rounded-full text-surface-600 opacity-60 transition hover:bg-error-100 hover:text-error-700 focus-visible:opacity-100 focus-visible:ring-2 focus-visible:ring-focus-ring focus-visible:outline-none md:size-8 md:opacity-0 md:group-hover:opacity-100 dark:hover:bg-error-950 dark:hover:text-error-400"
										><Trash2 class="size-4" aria-hidden="true" /></button
									>
								{/snippet}
							</AppTooltip>
							<span
								class={cn(
									'inline-flex size-7 shrink-0 items-center justify-center font-display text-sm md:size-8',
									feedbackDocument.comments > 0
										? 'rounded-full bg-primary-100 text-primary-700-300 dark:bg-surface-800'
										: 'text-surface-600 dark:text-surface-600'
								)}>{feedbackDocument.comments}</span
							>
						</div>
					</td>
				</tr>
			{/each}
			{#if hasLoadError || hasMore}
				<tr>
					<td colspan={selectedStudent ? 3 : 4} class="px-2 pt-2 lg:px-4">
						{#if hasLoadError}
							<div
								class="flex items-center justify-center gap-3 rounded-lg px-3 py-2 text-sm text-error-700-300"
								role="alert"
							>
								<span>{m.students_load_documents_failed()}</span>
								<button type="button" class="btn preset-tonal btn-sm" onclick={onretry}>
									{m.common_retry()}
								</button>
							</div>
						{:else}
							<button
								type="button"
								onclick={onloadMore}
								disabled={loading}
								class="flex w-full items-center justify-center gap-2 rounded-lg px-3 py-2 text-sm text-surface-700 hover:bg-surface-100-900 disabled:opacity-50 dark:text-surface-400"
							>
								{#if loading}<Loader class="size-4 animate-spin" aria-hidden="true" />{/if}
								{m.students_load_more_documents()}
							</button>
						{/if}
					</td>
				</tr>
			{/if}
			<tr>
				<td
					colspan={selectedStudent ? 3 : 4}
					data-table-footer
					class="sticky! bottom-0 bg-surface-50-950 p-0"
				>
					{#if selectedStudent}
						<button
							type="button"
							data-document-row-key="create"
							tabindex={activeRowKey === 'create' ? 0 : -1}
							onclick={() => oncreate(selectedStudent)}
							onfocus={() => (activeDocumentRowKeyId = 'create')}
							onkeydown={(event) => handleRowKeydown(event, 'create')}
							class="flex w-full items-center gap-2 rounded-lg px-2 py-2 text-left font-medium text-primary-700-300 hover:bg-surface-100-900 focus-visible:bg-surface-100-900 focus-visible:inset-ring-2 focus-visible:inset-ring-focus-ring focus-visible:outline-none lg:px-4"
							><Plus class="size-4 shrink-0" />{m.students_new_document_for({
								name: selectedStudent.name
							})}</button
						>
					{:else}
						<button
							type="button"
							onclick={onfocusSearch}
							class="flex w-full items-center gap-2 rounded-lg px-2 py-2 text-left text-surface-700 hover:bg-surface-100 hover:text-surface-900 focus-visible:bg-surface-100 focus-visible:inset-ring-2 focus-visible:inset-ring-focus-ring focus-visible:outline-none lg:px-4 dark:text-surface-400 dark:hover:bg-surface-900 dark:hover:text-surface-200 dark:focus-visible:bg-surface-900"
							><Plus class="size-4 shrink-0 opacity-60" />{m.students_new_document_hint()}</button
						>
					{/if}
				</td>
			</tr>
		</tbody>
	</table>
	{#if documents.length === 0 && loading}<div
			class="flex items-center justify-center gap-2 p-8 text-center text-surface-700 dark:text-surface-400"
			role="status"
		>
			<Loader class="size-4 animate-spin" aria-hidden="true" />
			{m.students_loading_documents()}
		</div>
	{:else if documents.length === 0 && !hasLoadError}<div
			class="p-8 text-center text-surface-700 dark:text-surface-400"
		>
			{m.students_no_documents()}
		</div>{/if}
</div>

{#snippet sortHeader(
	key: StaffFeedbackSortKey,
	label: string,
	align: 'left' | 'right',
	ariaLabel: string = label,
	labelVisibility: 'always' | 'desktop' | 'never' = 'always',
	cellClass: string = '',
	triggerClass: string = ''
)}
	<TableHeader
		{label}
		{ariaLabel}
		direction={sortKey === key ? sortDirection : null}
		active={activeSortKey === key}
		onsort={() => toggleSort(key)}
		onactive={() => (activeSortKey = key)}
		{align}
		{labelVisibility}
		class={cellClass}
		contentClass={cn(
			'gap-1 px-2 lg:gap-1.5 lg:px-4',
			align === 'right' && 'gap-1 pr-3.5 md:pr-4 lg:gap-1 lg:pr-1.5',
			triggerClass
		)}
		indicatorClass={align === 'right' ? 'max-lg:hidden' : ''}
	>
		{#snippet icon(iconClass)}
			{#if key === 'title'}<FileText class={iconClass} aria-hidden="true" />
			{:else if key === 'modified'}<Clock class={iconClass} aria-hidden="true" />
			{:else}<MessageCircle class={iconClass} aria-hidden="true" />{/if}
		{/snippet}
	</TableHeader>
{/snippet}
