<script lang="ts">
	import { Popover, Portal, SegmentedControl, Switch } from '@skeletonlabs/skeleton-svelte';
	import ArrowDownAZIcon from '@lucide/svelte/icons/arrow-down-a-z';
	import BoxesIcon from '@lucide/svelte/icons/boxes';
	import ChevronsDownUpIcon from '@lucide/svelte/icons/chevrons-down-up';
	import ChevronsUpDownIcon from '@lucide/svelte/icons/chevrons-up-down';
	import ClipboardListIcon from '@lucide/svelte/icons/clipboard-list';
	import Clock3Icon from '@lucide/svelte/icons/clock-3';
	import EyeOffIcon from '@lucide/svelte/icons/eye-off';
	import FileCheck2Icon from '@lucide/svelte/icons/file-check-2';
	import FileXIcon from '@lucide/svelte/icons/file-x';
	import ListOrderedIcon from '@lucide/svelte/icons/list-ordered';
	import MessageSquareIcon from '@lucide/svelte/icons/message-square';
	import RotateCcwIcon from '@lucide/svelte/icons/rotate-ccw';
	import SlidersHorizontalIcon from '@lucide/svelte/icons/sliders-horizontal';
	import { floatingSurfaceClass } from '$lib/components/floating-surface';
	import {
		segmentedControlClass,
		segmentedIndicatorClass,
		segmentedItemClass,
		segmentedItemTextClass
	} from '$lib/components/segmented-control';
	import type { PersistedState } from '$lib/stores/persisted.svelte';
	import type { TreeViewMode } from '$lib/submissions/model/file-tree';
	import type { TreeSortMode } from '$lib/utils/tree-view';
	import type { TreeSettings } from './tree-settings';
	import { m } from '$lib/paraglide/messages';
	import { cn } from '$lib/utils/tailwind';

	let {
		settings,
		onExpandAll,
		onCollapseAll,
		emptyFileCount,
		onCloseEmptyFiles
	}: {
		settings: PersistedState<TreeSettings>;
		onExpandAll: () => void;
		onCollapseAll: () => void;
		emptyFileCount: number;
		onCloseEmptyFiles: () => void;
	} = $props();

	const viewOptions: { value: TreeViewMode; label: () => string; icon: typeof BoxesIcon }[] = [
		{ value: 'module', label: m.tree_settings_view_module, icon: BoxesIcon },
		{ value: 'assignment', label: m.tree_settings_view_assignment, icon: ClipboardListIcon }
	];

	const sortOptions: {
		value: TreeSortMode;
		label: () => string;
		icon: typeof ListOrderedIcon;
	}[] = [
		{ value: 'course', label: m.tree_settings_sort_course, icon: ListOrderedIcon },
		{ value: 'latest', label: m.tree_settings_sort_latest, icon: Clock3Icon },
		{ value: 'name', label: m.tree_settings_sort_name, icon: ArrowDownAZIcon }
	];

	type FilterKey = 'hideNoSubmissions' | 'onlyCommented' | 'onlyInDocument';
	const filterOptions: {
		key: FilterKey;
		label: () => string;
		icon: typeof EyeOffIcon;
	}[] = [
		{
			key: 'hideNoSubmissions',
			label: m.tree_settings_hide_no_submissions,
			icon: EyeOffIcon
		},
		{ key: 'onlyCommented', label: m.tree_settings_only_commented, icon: MessageSquareIcon },
		{ key: 'onlyInDocument', label: m.tree_settings_only_in_document, icon: FileCheck2Icon }
	];
</script>

<Popover positioning={{ placement: 'bottom-end', gutter: 4, fitViewport: true }}>
	<Popover.Trigger
		aria-label={m.tree_settings_button()}
		title={m.tree_settings_button()}
		class="relative btn-icon shrink-0 preset-outlined-surface-300-700 bg-surface-50-950 btn-icon-sm"
	>
		<SlidersHorizontalIcon size={16} aria-hidden="true" />
		{#if !settings.isDefault}
			<span
				class="absolute -top-0.5 -right-0.5 size-2 rounded-full bg-primary-500 ring-2 ring-surface-50 dark:ring-surface-900"
			>
				<span class="sr-only">{m.tree_settings_active()}</span>
			</span>
		{/if}
	</Popover.Trigger>
	<Portal>
		<Popover.Positioner class="z-50!">
			<Popover.Content
				style="max-width: min(var(--available-width, 100dvw), calc(100dvw - env(safe-area-inset-left) - env(safe-area-inset-right) - 2rem)); max-height: min(var(--available-height, 100dvh), calc(100dvh - env(safe-area-inset-top) - env(safe-area-inset-bottom) - 2rem));"
				class={cn(floatingSurfaceClass, 'relative w-72 overflow-y-auto p-3')}
			>
				<div class="flex flex-col gap-3 text-sm">
					<button
						type="button"
						onclick={() => settings.reset()}
						disabled={settings.isDefault}
						aria-label={m.tree_settings_reset()}
						title={m.tree_settings_reset()}
						class="absolute top-2.5 right-2.5 z-20 btn-icon preset-tonal btn-icon-xs disabled:pointer-events-none disabled:opacity-40"
					>
						<RotateCcwIcon size={14} aria-hidden="true" />
					</button>

					<SegmentedControl
						value={settings.value.view}
						onValueChange={(details) => {
							if (details.value) settings.value.view = details.value as TreeViewMode;
						}}
					>
						<SegmentedControl.Label class="pr-8 text-xs font-semibold text-surface-800-200">
							{m.tree_settings_view()}
						</SegmentedControl.Label>
						<SegmentedControl.Control class={cn(segmentedControlClass, 'grid w-full grid-cols-2')}>
							<SegmentedControl.Indicator class={segmentedIndicatorClass} />
							{#each viewOptions as option (option.value)}
								{@const Icon = option.icon}
								<SegmentedControl.Item
									value={option.value}
									class={cn(segmentedItemClass, 'min-w-0 gap-1.5 px-2 py-1.5 btn-sm')}
								>
									<SegmentedControl.ItemText
										class={cn(
											segmentedItemTextClass,
											'flex min-w-0 items-center justify-center gap-1.5'
										)}
									>
										<Icon size={14} aria-hidden="true" />
										<span class="whitespace-nowrap">{option.label()}</span>
									</SegmentedControl.ItemText>
									<SegmentedControl.ItemHiddenInput />
								</SegmentedControl.Item>
							{/each}
						</SegmentedControl.Control>
					</SegmentedControl>

					<SegmentedControl
						orientation="vertical"
						value={settings.value.sort}
						onValueChange={(details) => {
							if (details.value) settings.value.sort = details.value as TreeSortMode;
						}}
					>
						<SegmentedControl.Label class="text-xs font-semibold text-surface-800-200">
							{m.tree_settings_sort()}
						</SegmentedControl.Label>
						<SegmentedControl.Control class={cn(segmentedControlClass, 'w-full')}>
							<SegmentedControl.Indicator class={segmentedIndicatorClass} />
							{#each sortOptions as option (option.value)}
								{@const Icon = option.icon}
								<SegmentedControl.Item
									value={option.value}
									class={cn(
										segmentedItemClass,
										'w-full justify-start px-2 py-1.5 text-left btn-sm'
									)}
								>
									<SegmentedControl.ItemText
										class={cn(segmentedItemTextClass, 'flex items-center gap-2')}
									>
										<Icon size={14} class="shrink-0" aria-hidden="true" />
										<span>{option.label()}</span>
									</SegmentedControl.ItemText>
									<SegmentedControl.ItemHiddenInput />
								</SegmentedControl.Item>
							{/each}
						</SegmentedControl.Control>
					</SegmentedControl>

					<fieldset class="space-y-1.5">
						<legend class="text-xs font-semibold text-surface-800-200">
							{m.tree_settings_filters()}
						</legend>
						<div class="flex flex-col gap-1">
							{#each filterOptions as option (option.key)}
								{@const Icon = option.icon}
								<Switch
									checked={settings.value[option.key]}
									onCheckedChange={(details) => (settings.value[option.key] = details.checked)}
									class="w-full cursor-pointer rounded-lg border border-transparent px-2 py-1.5 text-surface-800-200 transition hover:border-surface-200-800 hover:bg-surface-100 data-[state=checked]:border-primary-200-800 data-[state=checked]:bg-primary-50/70 dark:hover:bg-surface-800/60 dark:data-[state=checked]:bg-primary-950/30"
								>
									<Icon size={15} class="shrink-0 text-surface-800-200" aria-hidden="true" />
									<Switch.Label class="min-w-0 flex-1 text-sm leading-tight font-normal">
										{option.label()}
									</Switch.Label>
									<Switch.Control class="shrink-0">
										<Switch.Thumb />
									</Switch.Control>
									<Switch.HiddenInput />
								</Switch>
							{/each}
						</div>
					</fieldset>

					{#if emptyFileCount > 0}
						<button
							type="button"
							onclick={onCloseEmptyFiles}
							title={m.composer_close_empty_files()}
							class="btn w-full min-w-0 justify-start preset-tonal btn-xs"
						>
							<FileXIcon aria-hidden="true" />
							<span class="min-w-0 flex-1 truncate text-left">
								{m.composer_close_empty_files()}
							</span>
							<span class="badge shrink-0 preset-filled">{emptyFileCount}</span>
						</button>
					{/if}

					<div class="grid grid-cols-2 gap-1.5 border-t border-surface-300-700 pt-2.5">
						<button
							type="button"
							onclick={onExpandAll}
							class="btn min-w-0 gap-1.5 preset-tonal whitespace-nowrap btn-sm"
						>
							<ChevronsUpDownIcon size={14} aria-hidden="true" />
							{m.tree_settings_expand_all()}
						</button>
						<button
							type="button"
							onclick={onCollapseAll}
							class="btn min-w-0 gap-1.5 preset-tonal whitespace-nowrap btn-sm"
						>
							<ChevronsDownUpIcon size={14} aria-hidden="true" />
							{m.tree_settings_collapse_all()}
						</button>
					</div>
				</div>
			</Popover.Content>
		</Popover.Positioner>
	</Portal>
</Popover>
