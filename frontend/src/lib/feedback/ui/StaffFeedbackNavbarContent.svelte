<script lang="ts">
	import XIcon from '@lucide/svelte/icons/x';
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import NavbarCrumbButton from '$lib/navbar/NavbarCrumbButton.svelte';
	import type {
		StaffFeedbackNavbarLiveController,
		WorkspaceNavbarViewModel
	} from '$lib/navbar/workspace-navbar';
	import { m } from '$lib/paraglide/messages';

	let {
		data,
		controller,
		part
	}: {
		data: Extract<WorkspaceNavbarViewModel, { kind: 'staff-feedback' }>;
		controller: StaffFeedbackNavbarLiveController | null;
		part: 'actions' | 'mobile-title' | 'tools';
	} = $props();

	const view = $derived(controller ?? data);
</script>

{#if part === 'actions' && view.selectedStudentId !== null}
	<div class="contents" data-page-navbar="staff-feedback-actions">
		<NavbarCrumbButton
			onclick={() => controller?.clearStudent()}
			aria-label={m.students_clear()}
			title={m.students_clear()}
			class="hidden max-w-48 font-medium lg:flex"
		>
			{#if view.selectedStudentName === undefined}
				<SkeletonBar as="span" class="inline-block h-4 w-24 animate-pulse rounded" />
			{:else}
				<span class="truncate">{view.selectedStudentName}</span>
			{/if}
			<XIcon class="size-3.5 shrink-0" aria-hidden="true" />
		</NavbarCrumbButton>
	</div>
{:else if part === 'mobile-title' && view.selectedStudentId !== null}
	<div class="contents" data-page-navbar="staff-feedback-mobile-title">
		<NavbarCrumbButton
			onclick={() => controller?.clearStudent()}
			aria-label={m.students_clear()}
			title={m.students_clear()}
			separator={false}
			class="max-w-48 font-medium"
		>
			{#if view.selectedStudentName === undefined}
				<SkeletonBar as="span" class="inline-block h-4 w-24 animate-pulse rounded" />
			{:else}
				<span class="truncate">{view.selectedStudentName}</span>
			{/if}
			<XIcon class="size-3.5 shrink-0" aria-hidden="true" />
		</NavbarCrumbButton>
	</div>
{/if}
