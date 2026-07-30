<script lang="ts">
	import ChevronsUpDownIcon from '@lucide/svelte/icons/chevrons-up-down';
	import EyeIcon from '@lucide/svelte/icons/eye';
	import EyeOffIcon from '@lucide/svelte/icons/eye-off';
	import MailIcon from '@lucide/svelte/icons/mail';
	import Redo2Icon from '@lucide/svelte/icons/redo-2';
	import Undo2Icon from '@lucide/svelte/icons/undo-2';
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import AppTooltip from '$lib/components/AppTooltip.svelte';
	import NavbarCrumbButton from '$lib/navbar/NavbarCrumbButton.svelte';
	import NavbarSeparator from '$lib/navbar/NavbarSeparator.svelte';
	import { m } from '$lib/paraglide/messages';
	import type {
		ReviewNavbarLiveController,
		WorkspaceNavbarViewModel
	} from '$lib/navbar/workspace-navbar';
	import DocumentSwitcher from './DocumentSwitcher.svelte';
	import { cn, navbarIconButton } from '$lib/utils/tailwind';

	let {
		data,
		controller,
		part
	}: {
		data: Extract<WorkspaceNavbarViewModel, { kind: 'review' }>;
		controller: ReviewNavbarLiveController | null;
		part: 'actions' | 'mobile-title' | 'tools';
	} = $props();

	const view = $derived(controller ?? data);

	const publicationActionLabel = $derived(
		view.currentDocument.sharedWithStudent ? m.document_unpublish() : m.document_publish()
	);
</script>

{#if part === 'actions'}
	<div class="hidden min-w-0 items-center overflow-hidden lg:flex" data-review-navbar="actions">
		<NavbarCrumbButton
			onclick={() => controller?.switchStudent()}
			title={m.students_switch()}
			data-review-student-switcher
		>
			{#if view.studentName === undefined}
				<SkeletonBar as="span" class="inline-block h-4 w-24 animate-pulse rounded" />
			{:else}
				<span class="max-w-40 truncate">{view.studentName ?? view.studentId}</span>
			{/if}
			<ChevronsUpDownIcon class="size-3.5 shrink-0 text-surface-700" />
		</NavbarCrumbButton>
		<NavbarSeparator visibility="always" />
		<DocumentSwitcher
			documents={view.documents}
			currentId={view.currentDocument.id}
			currentTitle={view.currentDocument.title}
			currentShared={view.currentDocument.sharedWithStudent}
			currentUpdatedAtMillis={view.currentDocument.updatedAtMillis}
			feedbacksBase={view.feedbacksBase}
			studentId={view.studentId}
			hasMore={view.hasMoreDocuments}
			loadingMore={view.documentsLoading}
			loadError={view.documentsLoadError}
			onloadMore={() => controller?.loadMoreDocuments()}
		/>
	</div>
{:else if part === 'mobile-title'}
	<div class="contents" data-review-navbar="mobile-title">
		<NavbarCrumbButton
			onclick={() => controller?.switchStudent()}
			title={m.students_switch()}
			separator={false}
			class="max-w-48 font-medium"
			data-review-student-switcher
		>
			{#if view.studentName === undefined}
				<SkeletonBar as="span" class="inline-block h-4 w-24 animate-pulse rounded" />
			{:else}
				<span class="truncate">{view.studentName ?? view.studentId}</span>
			{/if}
			<ChevronsUpDownIcon class="size-3.5 shrink-0 text-surface-700" />
		</NavbarCrumbButton>
	</div>
{:else if part === 'tools'}
	<div class="flex shrink-0 items-center gap-1" data-review-navbar="tools">
		<AppTooltip text={m.review_undo()} placement="bottom">
			{#snippet trigger(attributes)}
				<span {...attributes} class="hidden md:inline-flex">
					<button
						type="button"
						onclick={() => controller?.undo()}
						disabled={!view.canUndo}
						aria-label={m.review_undo()}
						class={navbarIconButton}
					>
						<Undo2Icon class="size-4" aria-hidden="true" />
					</button>
				</span>
			{/snippet}
		</AppTooltip>
		<AppTooltip text={m.review_redo()} placement="bottom">
			{#snippet trigger(attributes)}
				<span {...attributes} class="hidden md:inline-flex">
					<button
						type="button"
						onclick={() => controller?.redo()}
						disabled={!view.canRedo}
						aria-label={m.review_redo()}
						class={navbarIconButton}
					>
						<Redo2Icon class="size-4" aria-hidden="true" />
					</button>
				</span>
			{/snippet}
		</AppTooltip>
		<AppTooltip text={m.email_preview_button()} placement="bottom">
			{#snippet trigger(attributes)}
				<span {...attributes} class="inline-flex">
					<button
						type="button"
						onclick={() => controller?.email()}
						aria-label={m.email_preview_button()}
						class={navbarIconButton}
						data-review-email
					>
						<MailIcon class="size-4" aria-hidden="true" />
					</button>
				</span>
			{/snippet}
		</AppTooltip>
		<AppTooltip text={publicationActionLabel} placement="bottom">
			{#snippet trigger(attributes)}
				<span {...attributes} class="inline-flex">
					<button
						type="button"
						onclick={() => controller?.changePublication(!view.currentDocument.sharedWithStudent)}
						aria-label={publicationActionLabel}
						aria-pressed={view.currentDocument.sharedWithStudent}
						class={cn(
							navbarIconButton,
							view.currentDocument.sharedWithStudent &&
								'bg-white/70 text-surface-900 shadow-sm ring-1 ring-surface-950/10 hover:bg-white/90'
						)}
						data-publication-status={view.currentDocument.sharedWithStudent ? 'published' : 'draft'}
					>
						{#if view.currentDocument.sharedWithStudent}
							<EyeIcon class="size-4" aria-hidden="true" />
						{:else}
							<EyeOffIcon class="size-4" aria-hidden="true" />
						{/if}
					</button>
				</span>
			{/snippet}
		</AppTooltip>
	</div>
{/if}
