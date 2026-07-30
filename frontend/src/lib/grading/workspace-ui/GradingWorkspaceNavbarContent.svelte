<script lang="ts">
	import ChevronLeftIcon from '@lucide/svelte/icons/chevron-left';
	import ChevronRightIcon from '@lucide/svelte/icons/chevron-right';
	import ChevronsUpDownIcon from '@lucide/svelte/icons/chevrons-up-down';
	import DownloadIcon from '@lucide/svelte/icons/download';
	import EllipsisVerticalIcon from '@lucide/svelte/icons/ellipsis-vertical';
	import ExternalLinkIcon from '@lucide/svelte/icons/external-link';
	import MessageSquareTextIcon from '@lucide/svelte/icons/message-square-text';
	import AplusFeedbackDialog from '$lib/aplus/AplusFeedbackDialog.svelte';
	import AppMenu from '$lib/components/AppMenu.svelte';
	import AppMenuItem from '$lib/components/AppMenuItem.svelte';
	import Kbd from '$lib/components/Kbd.svelte';
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import StatusPill from '$lib/grading/StatusPill.svelte';
	import NavbarCrumbButton from '$lib/navbar/NavbarCrumbButton.svelte';
	import NavbarSeparator from '$lib/navbar/NavbarSeparator.svelte';
	import type {
		GradingWorkspaceNavbarLiveController,
		WorkspaceNavbarViewModel
	} from '$lib/navbar/workspace-navbar';
	import { m } from '$lib/paraglide/messages';
	import { shortcuts } from '$lib/utils/keyboard-shortcuts';
	import { navbarIconButton } from '$lib/utils/tailwind';

	let {
		data,
		controller,
		part
	}: {
		data: Extract<WorkspaceNavbarViewModel, { kind: 'grading-workspace' }>;
		controller: GradingWorkspaceNavbarLiveController | null;
		part: 'actions' | 'mobile-title' | 'tools';
	} = $props();

	const view = $derived(controller ?? data);
	let feedbackOpen = $state(false);
</script>

{#if part === 'actions'}
	<div class="flex min-w-0 items-center" data-page-navbar="grading-workspace-actions">
		<NavbarSeparator />
		<button
			type="button"
			onclick={() => controller?.previousStudent()}
			onpointerenter={() => controller?.warmPreviousStudent()}
			onfocus={() => controller?.warmPreviousStudent()}
			disabled={view.switchingStudent || !view.canMovePrevious}
			aria-label={m.pages_prev_student()}
			title={m.pages_prev_student()}
			class={navbarIconButton}
		>
			<ChevronLeftIcon class="size-4" aria-hidden="true" />
		</button>
		<NavbarCrumbButton
			separator={false}
			onclick={() => controller?.openStudentSwitcher()}
			disabled={view.switchingStudent || view.studentState !== 'ready'}
			title={m.students_switch()}
		>
			{#if view.studentState === 'pending'}
				<SkeletonBar as="span" class="inline-block h-4 w-32 animate-pulse rounded" />
			{:else}
				<span class="max-w-60 truncate font-medium">{view.studentLabel}</span>
				{#if view.groupCount > 1}
					<span
						class="shrink-0 rounded-full bg-primary-100-900 px-1.5 py-0.5 text-[10px] font-medium text-surface-800-200"
					>
						{m.grading_queue_group({ count: view.groupCount })}
					</span>
				{/if}
				{#if view.assessmentStatus}
					<StatusPill status={view.assessmentStatus} variant="workspace" />
				{/if}
			{/if}
			<ChevronsUpDownIcon class="size-3.5 shrink-0 text-surface-700" aria-hidden="true" />
			<Kbd shortcut={shortcuts.switchStudent} class="max-md:hidden" />
		</NavbarCrumbButton>
		<button
			type="button"
			onclick={() => controller?.nextStudent()}
			onpointerenter={() => controller?.warmNextStudent()}
			onfocus={() => controller?.warmNextStudent()}
			disabled={view.switchingStudent || !view.canMoveNext}
			aria-label={m.pages_next_student()}
			title={m.pages_next_student()}
			class={navbarIconButton}
		>
			<ChevronRightIcon class="size-4" aria-hidden="true" />
		</button>
	</div>
{:else if part === 'tools'}
	<div class="contents" data-page-navbar="grading-workspace-tools">
		{#if view.toolsPending || view.submissionArchiveUrl || view.submissionAplusUrl || view.submissionFeedback}
			<AppMenu
				triggerTitle={m.pages_more_actions()}
				triggerClass={navbarIconButton}
				triggerDisabled={view.toolsPending}
				contentClass="w-56 p-1"
				positioning={{ placement: 'bottom-end' }}
			>
				{#snippet trigger()}
					<EllipsisVerticalIcon class="size-4" aria-hidden="true" />
				{/snippet}
				{#if view.submissionArchiveUrl}
					<AppMenuItem href={view.submissionArchiveUrl} reload class="flex items-center gap-2">
						<DownloadIcon class="size-4" aria-hidden="true" />
						{m.grading_archive_download()}
					</AppMenuItem>
				{/if}
				{#if view.submissionFeedback}
					<AppMenuItem onclick={() => (feedbackOpen = true)} class="flex items-center gap-2">
						<MessageSquareTextIcon class="size-4" aria-hidden="true" />
						{m.file_show_feedback()}
					</AppMenuItem>
				{/if}
				{#if view.submissionAplusUrl}
					<AppMenuItem
						href={view.submissionAplusUrl}
						target="_blank"
						rel="external noopener noreferrer"
						class="flex items-center gap-2"
					>
						<ExternalLinkIcon class="size-4" aria-hidden="true" />
						{m.students_open_in_aplus()}
					</AppMenuItem>
				{/if}
			</AppMenu>
		{/if}
		{#if feedbackOpen && view.submissionFeedback}
			<AplusFeedbackDialog
				feedback={view.submissionFeedback}
				href={view.submissionAplusUrl}
				onclose={() => (feedbackOpen = false)}
			/>
		{/if}
	</div>
{/if}
