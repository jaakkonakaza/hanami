<script lang="ts">
	import { goto } from '$app/navigation';
	import ClockIcon from '@lucide/svelte/icons/clock';
	import ChevronDownIcon from '@lucide/svelte/icons/chevron-down';
	import MessageCircleIcon from '@lucide/svelte/icons/message-circle';
	import PlusIcon from '@lucide/svelte/icons/plus';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import RefreshCwIcon from '@lucide/svelte/icons/refresh-cw';
	import type { SingleSelectOption } from '$lib/components/SingleSelectCombobox.svelte';
	import NavbarCombobox from '$lib/navbar/NavbarCombobox.svelte';
	import { m } from '$lib/paraglide/messages';
	import type { ReviewDocumentSummary } from '$lib/review/review-workspace';
	import { formatDay } from '$lib/utils/date';
	import { cn, navbarIconButton } from '$lib/utils/tailwind';

	type DocumentOption = SingleSelectOption & {
		kind: 'document' | 'new';
		commentCount: number;
		sharedWithStudent: boolean;
		updatedAtMillis: number | null;
	};

	let {
		documents,
		currentId,
		currentTitle,
		currentShared,
		currentUpdatedAtMillis,
		feedbacksBase,
		studentId,
		hasMore = false,
		loadingMore = false,
		loadError = false,
		onloadMore = () => undefined
	}: {
		documents: ReviewDocumentSummary[];
		currentId: string | null;
		currentTitle: string;
		currentShared: boolean;
		currentUpdatedAtMillis: number | null;
		feedbacksBase: string;
		studentId: string;
		hasMore?: boolean;
		loadingMore?: boolean;
		loadError?: boolean;
		onloadMore?: () => void;
	} = $props();

	const currentUrl = $derived(
		currentId === null
			? `${feedbacksBase}/new?student=${studentId}`
			: `${feedbacksBase}/${currentId}`
	);
	const options = $derived.by<DocumentOption[]>(() => {
		const listed = documents.map<DocumentOption>((document) => ({
			value: `${feedbacksBase}/${document.id}`,
			label: document.title.trim() || m.students_untitled(),
			kind: 'document',
			commentCount: document.commentCount,
			sharedWithStudent: document.sharedWithStudent,
			updatedAtMillis: document.updatedAtMillis
		}));

		if (currentId !== null) {
			const currentIndex = listed.findIndex((option) => option.value === currentUrl);
			const current: DocumentOption = {
				value: currentUrl,
				label: currentTitle.trim() || m.students_untitled(),
				kind: 'document',
				commentCount: currentIndex === -1 ? 0 : listed[currentIndex].commentCount,
				sharedWithStudent: currentShared,
				updatedAtMillis:
					currentUpdatedAtMillis ??
					(currentIndex === -1 ? null : listed[currentIndex].updatedAtMillis)
			};
			if (currentIndex === -1) listed.unshift(current);
			else listed[currentIndex] = current;
		}

		return [
			...listed,
			{
				value: `${feedbacksBase}/new?student=${studentId}`,
				label: m.students_new_document(),
				kind: 'new',
				commentCount: 0,
				sharedWithStudent: false,
				updatedAtMillis: null
			}
		];
	});
	const loadMoreLabel = $derived(loadError ? m.common_retry() : m.students_load_more_documents());
</script>

{#snippet optionContent(option: SingleSelectOption)}
	{@const document = option as DocumentOption}
	{#if document?.kind === 'new'}
		<span class="flex min-w-0 grow items-center gap-2 font-medium">
			<PlusIcon class="size-3.5 shrink-0" aria-hidden="true" />
			{document.label}
		</span>
	{:else if document}
		<span class="min-w-0 grow">
			<span class="block truncate font-medium">{document.label}</span>
			<span class="mt-1 flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-surface-600-400">
				{#if document.updatedAtMillis !== null}
					<span class="flex items-center gap-1">
						<ClockIcon class="size-3" aria-hidden="true" />
						{formatDay(document.updatedAtMillis)}
					</span>
				{/if}
				<span class="flex items-center gap-1">
					<MessageCircleIcon class="size-3" aria-hidden="true" />
					{m.code_tree_comment_count({ count: document.commentCount })}
				</span>
			</span>
		</span>
		<span
			class={cn(
				'shrink-0 rounded-full px-2 py-0.5 text-xs font-normal',
				document.sharedWithStudent
					? 'bg-success-100 text-success-900 dark:bg-success-900/40 dark:text-success-300'
					: 'bg-surface-200-800 text-surface-700-300'
			)}
		>
			{document.sharedWithStudent ? m.document_status_published() : m.document_status_draft()}
		</span>
	{/if}
{/snippet}

{#snippet action()}
	{#if loadError || hasMore}
		<button
			type="button"
			onclick={onloadMore}
			disabled={loadingMore}
			aria-label={loadMoreLabel}
			aria-busy={loadingMore}
			title={loadMoreLabel}
			class={cn(navbarIconButton, loadError && 'text-error-800')}
			data-document-load-more
		>
			{#if loadingMore}
				<LoaderIcon class="size-4 animate-spin" aria-hidden="true" />
			{:else if loadError}
				<RefreshCwIcon class="size-4" aria-hidden="true" />
			{:else}
				<ChevronDownIcon class="size-4" aria-hidden="true" />
			{/if}
		</button>
	{/if}
{/snippet}

<NavbarCombobox
	label={m.students_documents_title()}
	placeholder={m.students_documents_title()}
	{options}
	value={currentUrl}
	onchange={(value) => {
		if (value && value !== currentUrl) void goto(value);
	}}
	option={optionContent}
	{action}
/>
