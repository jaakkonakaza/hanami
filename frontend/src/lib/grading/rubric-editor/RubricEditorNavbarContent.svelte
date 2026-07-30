<script lang="ts">
	import ArrowLeftRightIcon from '@lucide/svelte/icons/arrow-left-right';
	import ChevronLeftIcon from '@lucide/svelte/icons/chevron-left';
	import ChevronRightIcon from '@lucide/svelte/icons/chevron-right';
	import ChevronsUpDownIcon from '@lucide/svelte/icons/chevrons-up-down';
	import FileJsonIcon from '@lucide/svelte/icons/file-json';
	import MoreHorizontalIcon from '@lucide/svelte/icons/more-horizontal';
	import Trash2Icon from '@lucide/svelte/icons/trash-2';
	import AppMenu from '$lib/components/AppMenu.svelte';
	import AppMenuItem from '$lib/components/AppMenuItem.svelte';
	import Kbd from '$lib/components/Kbd.svelte';
	import SaveToolbar from '$lib/components/SaveToolbar.svelte';
	import NavbarCrumbButton from '$lib/navbar/NavbarCrumbButton.svelte';
	import NavbarSeparator from '$lib/navbar/NavbarSeparator.svelte';
	import type {
		RubricEditorNavbarLiveController,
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
		data: Extract<WorkspaceNavbarViewModel, { kind: 'rubric-editor' }>;
		controller: RubricEditorNavbarLiveController | null;
		part: 'actions' | 'mobile-title' | 'tools';
	} = $props();

	const view = $derived(controller ?? data);
	const rubricTitle = $derived(view.rubricTitle.trim() || m.rubrics_untitled());
	const saveState = $derived({
		status: view.save.status,
		saving: view.save.saving,
		dirty: view.save.dirty,
		save: () => controller?.saveRubric() ?? Promise.resolve(false),
		discard: () => controller?.discardRubric()
	});
	let menuTrigger = $state<HTMLButtonElement | null>(null);
</script>

{#if part === 'actions'}
	<div
		class="hidden min-w-0 items-center overflow-hidden lg:flex"
		data-page-navbar="rubric-editor-actions"
	>
		<NavbarSeparator visibility="always" />
		<button
			type="button"
			onclick={() => controller?.previousExercise()}
			disabled={view.exerciseIndex <= 0}
			aria-label={m.rubrics_exercise_previous()}
			title={m.rubrics_exercise_previous()}
			class={navbarIconButton}
		>
			<ChevronLeftIcon class="size-4" aria-hidden="true" />
		</button>
		<NavbarCrumbButton
			separator={false}
			onclick={(event) => controller?.openExerciseSwitcher(event.currentTarget)}
			title={m.rubrics_exercise_switch()}
			class="text-left"
		>
			<span class="min-w-0">
				<span class="block max-w-64 truncate text-sm font-medium">{rubricTitle}</span>
			</span>
			<ChevronsUpDownIcon class="size-3.5 shrink-0 text-surface-700" aria-hidden="true" />
			<Kbd shortcut={shortcuts.switchStudent} class="max-lg:hidden" />
		</NavbarCrumbButton>
		<button
			type="button"
			onclick={() => controller?.nextExercise()}
			disabled={view.exerciseIndex < 0 || view.exerciseIndex >= view.exerciseCount - 1}
			aria-label={m.rubrics_exercise_next()}
			title={m.rubrics_exercise_next()}
			class={navbarIconButton}
		>
			<ChevronRightIcon class="size-4" aria-hidden="true" />
		</button>
	</div>
{:else if part === 'mobile-title'}
	<div class="contents" data-page-navbar="rubric-editor-mobile-title">
		<NavbarCrumbButton
			separator={false}
			onclick={(event) => controller?.openExerciseSwitcher(event.currentTarget)}
			title={m.rubrics_exercise_switch()}
			class="gap-1 text-left"
		>
			<span class="min-w-0">
				<span class="block max-w-36 truncate text-sm font-medium">{rubricTitle}</span>
			</span>
			<ChevronsUpDownIcon class="size-3.5 shrink-0 text-surface-700" aria-hidden="true" />
		</NavbarCrumbButton>
	</div>
{:else if part === 'tools'}
	<div class="flex shrink-0 items-center gap-1" data-page-navbar="rubric-editor-tools">
		{#if view.isTeacher}
			<SaveToolbar
				state={saveState}
				disabled={view.save.disabled}
				formValid={view.save.formValid}
			/>
			<AppMenu
				bind:triggerElement={menuTrigger}
				triggerDisabled={view.save.saving || view.save.disabled}
				triggerTitle={m.pages_more_actions()}
				triggerClass={navbarIconButton}
				contentClass="w-48 p-1"
			>
				{#snippet trigger()}<MoreHorizontalIcon class="size-4" aria-hidden="true" />{/snippet}
				<AppMenuItem
					onclick={() => menuTrigger && controller?.openConfiguration(menuTrigger)}
					class="flex items-center gap-2"
				>
					<FileJsonIcon class="size-4" aria-hidden="true" />
					{m.rubrics_configuration_edit()}
				</AppMenuItem>
				{#if view.canChangeType}
					<AppMenuItem
						onclick={() => menuTrigger && controller?.openChangeType(menuTrigger)}
						class="flex items-center gap-2"
					>
						<ArrowLeftRightIcon class="size-4" aria-hidden="true" />
						{m.rubrics_change_type()}
					</AppMenuItem>
				{/if}
				{#if !view.isNew}
					<AppMenuItem
						onclick={() => menuTrigger && controller?.openDelete(menuTrigger)}
						danger
						class="flex items-center gap-2"
					>
						<Trash2Icon class="size-4" aria-hidden="true" />
						{m.common_delete()}
					</AppMenuItem>
				{/if}
			</AppMenu>
		{/if}
	</div>
{/if}
