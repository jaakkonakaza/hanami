<script lang="ts">
	import CopyPlusIcon from '@lucide/svelte/icons/copy-plus';
	import HistoryIcon from '@lucide/svelte/icons/history';
	import RefreshCwIcon from '@lucide/svelte/icons/refresh-cw';
	import StarIcon from '@lucide/svelte/icons/star';
	import { SegmentedControl } from '@skeletonlabs/skeleton-svelte';
	import {
		segmentedControlClass,
		segmentedIndicatorClass,
		segmentedItemClass,
		segmentedItemTextClass
	} from '$lib/components/segmented-control';
	import AppMenu from '$lib/components/AppMenu.svelte';
	import VersionList from '$lib/submissions/ui/VersionList.svelte';
	import type { SubmissionItem } from '$lib/submissions/model/submission-item';
	import type { ReviewState, FileBlockView } from '$lib/review/review-state.svelte';
	import { m } from '$lib/paraglide/messages';
	import { formatDateValue, formatFullDateTime } from '$lib/utils/date';
	import { cn } from '$lib/utils/tailwind';

	type VersionAction = 'replace' | 'add';

	let {
		review,
		view,
		open = $bindable(false),
		onSwitch,
		onAddAsBlock
	}: {
		review: ReviewState;
		view: FileBlockView;
		open?: boolean;
		onSwitch: (exerciseId: number, submissionId: number) => void;
		onAddAsBlock: (exerciseId: number, submissionId: number) => void;
	} = $props();

	let action = $state<VersionAction>('replace');

	const options = $derived.by(() => {
		const { weekId, module, filename } = view.block.ref;
		return review.versionsFor({ weekId, module, filename });
	});

	const currentValue = $derived(`${view.block.ref.exerciseId}:${view.block.ref.submissionId}`);

	const currentOption = $derived(
		options.find((option) => `${option.exerciseId}:${option.submissionId}` === currentValue)
	);

	const formatTime = (iso: string) => formatFullDateTime(iso, review.lang);
	const formatCompactTime = (iso: string) =>
		formatDateValue(
			iso,
			{ month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit' },
			review.lang
		);

	const items = $derived(
		options.map(
			(option): SubmissionItem => ({
				value: `${option.exerciseId}:${option.submissionId}`,
				label:
					formatCompactTime(option.submissionTime) +
					(option.commentCount > 0
						? ` · ${m.code_tree_comment_count({ count: option.commentCount })}`
						: ''),
				group: option.assignmentName,
				points: option.grade,
				maxPoints: option.maxPoints,
				isBest: option.isBest
			})
		)
	);

	function onSelect(value: string) {
		const [exerciseId, submissionId] = value.split(':').map(Number);
		if (action === 'add') onAddAsBlock(exerciseId, submissionId);
		else onSwitch(exerciseId, submissionId);
		action = 'replace';
		open = false;
	}
</script>

<AppMenu
	menu={false}
	bind:open={
		() => open,
		(value) => {
			open = value;
			if (!value) action = 'replace';
		}
	}
	positioning={{ placement: 'bottom-end' }}
	triggerTitle={currentOption ? formatTime(currentOption.submissionTime) : m.code_versions_label()}
	triggerClass="flex min-w-0 items-center gap-1.5 rounded-md px-2 py-1 text-xs font-medium text-surface-800-200 hover:bg-primary-200 dark:hover:bg-primary-900"
	contentClass="flex max-h-80 w-80 max-w-[calc(100vw-2rem)] flex-col overflow-hidden border-surface-300-700! p-2"
>
	{#snippet trigger()}
		{#if currentOption}
			{#if currentOption.isBest}
				<StarIcon
					class="size-3.5 shrink-0 fill-primary-500 text-primary-800 dark:fill-primary-400 dark:text-primary-300"
					aria-hidden="true"
				/>
				<span class="sr-only">{m.code_versions_best_badge()}</span>
			{:else}
				<HistoryIcon class="size-3.5 shrink-0" aria-hidden="true" />
			{/if}
			<time datetime={currentOption.submissionTime} class="truncate">
				{formatCompactTime(currentOption.submissionTime)}
			</time>
		{:else}
			<HistoryIcon class="size-3.5 shrink-0" aria-hidden="true" />
			<span class="truncate">{m.code_versions_label()}</span>
		{/if}
	{/snippet}
	<SegmentedControl
		value={action}
		onValueChange={(details) => {
			if (details.value) action = details.value as VersionAction;
		}}
	>
		<SegmentedControl.Label class="sr-only">
			{m.composer_version_action()}
		</SegmentedControl.Label>
		<SegmentedControl.Control class={cn(segmentedControlClass, 'relative grid w-full grid-cols-2')}>
			<SegmentedControl.Indicator class={segmentedIndicatorClass} />
			{#each [{ value: 'replace', label: m.composer_version_replace(), icon: RefreshCwIcon }, { value: 'add', label: m.composer_version_add(), icon: CopyPlusIcon }] as option (option.value)}
				<SegmentedControl.Item
					value={option.value}
					class={cn(segmentedItemClass, 'px-2 py-1.5 text-xs')}
				>
					<SegmentedControl.ItemText
						class={cn(segmentedItemTextClass, 'flex items-center gap-1.5')}
					>
						<option.icon class="size-3.5" aria-hidden="true" />
						{option.label}
					</SegmentedControl.ItemText>
					<SegmentedControl.ItemHiddenInput />
				</SegmentedControl.Item>
			{/each}
		</SegmentedControl.Control>
	</SegmentedControl>
	<div class="min-h-0 overflow-y-auto pt-2">
		<VersionList {items} value={action === 'replace' ? currentValue : null} {onSelect} />
	</div>
</AppMenu>
