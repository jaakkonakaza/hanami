<script lang="ts">
	import FileText from '@lucide/svelte/icons/file-text';
	import User from '@lucide/svelte/icons/user';
	import { SegmentedControl } from '@skeletonlabs/skeleton-svelte';
	import {
		segmentedControlClass,
		segmentedIndicatorClass,
		segmentedItemClass,
		segmentedItemTextClass
	} from '$lib/components/segmented-control';
	import type { StaffFeedbackMobilePane } from '$lib/feedback/model/staff-feedbacks';
	import { m } from '$lib/paraglide/messages';
	import { cn } from '$lib/utils/tailwind';

	let {
		value,
		onchange
	}: { value: StaffFeedbackMobilePane; onchange: (pane: StaffFeedbackMobilePane) => void } =
		$props();

	const panes = $derived([
		{ value: 'students' as const, label: m.students_title(), icon: User },
		{ value: 'documents' as const, label: m.students_documents_title(), icon: FileText }
	]);
</script>

<SegmentedControl
	{value}
	onValueChange={(details) => {
		if (details.value === 'students' || details.value === 'documents') onchange(details.value);
	}}
>
	<SegmentedControl.Control class={cn(segmentedControlClass, 'relative grid w-full grid-cols-2')}>
		<SegmentedControl.Indicator class={segmentedIndicatorClass} />
		{#each panes as pane (pane.value)}
			{@const Icon = pane.icon}
			<SegmentedControl.Item
				value={pane.value}
				class={cn(segmentedItemClass, 'px-3 py-1.5 text-sm')}
			>
				<SegmentedControl.ItemText class={cn(segmentedItemTextClass, 'flex items-center gap-1.5')}>
					<Icon class="size-3.5" aria-hidden="true" />
					{pane.label}
				</SegmentedControl.ItemText>
				<SegmentedControl.ItemHiddenInput />
			</SegmentedControl.Item>
		{/each}
	</SegmentedControl.Control>
</SegmentedControl>
