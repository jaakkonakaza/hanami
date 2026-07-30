<script lang="ts">
	import ExternalLink from '@lucide/svelte/icons/external-link';
	import X from '@lucide/svelte/icons/x';
	import type { AplusUserTag as AplusUserTagData } from '$lib/aplus/user-tags';
	import AplusUserTag from '$lib/aplus/UserTag.svelte';
	import AppTooltip from '$lib/components/AppTooltip.svelte';
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import type {
		StaffFeedbackStudent,
		StudentPointsState
	} from '$lib/feedback/model/staff-feedbacks';
	import { m } from '$lib/paraglide/messages';
	import { formatNumber } from '$lib/utils/number';
	import { cn } from '$lib/utils/tailwind';

	let {
		student,
		points,
		tagsBySlug,
		activeTags,
		aplusUrl,
		onclear,
		ontoggleTag
	}: {
		student: StaffFeedbackStudent;
		points: StudentPointsState;
		tagsBySlug: Map<string, AplusUserTagData>;
		activeTags: string[];
		aplusUrl: string | null;
		onclear: () => void;
		ontoggleTag: (slug: string) => void;
	} = $props();
</script>

<div class="space-y-1.5 px-2 pb-3 md:px-4">
	<div class="flex items-start justify-between gap-2">
		<div class="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1.5">
			<h2 class="text-xl font-medium text-surface-950 dark:text-surface-100">{student.name}</h2>
			<div class="flex flex-wrap items-center gap-1">
				{#each student.tagSlugs as slug (slug)}
					{@const tag = tagsBySlug.get(slug)}
					<AplusUserTag
						{tag}
						label={tag?.name ?? slug}
						pressed={activeTags.includes(slug)}
						onclick={() => ontoggleTag(slug)}
					/>
				{/each}
			</div>
		</div>
		<AppTooltip text={m.students_clear()}>
			{#snippet trigger(attributes)}
				<button
					{...attributes}
					type="button"
					onclick={(event) => {
						attributes.onclick?.(event);
						onclear();
					}}
					aria-label={m.students_clear()}
					class="flex size-7 shrink-0 items-center justify-center rounded-full text-surface-700 hover:bg-surface-100 hover:text-surface-900 dark:text-surface-400 dark:hover:bg-surface-800 dark:hover:text-surface-100"
				>
					<X class="size-4" aria-hidden="true" />
				</button>
			{/snippet}
		</AppTooltip>
	</div>
	<div
		class="flex flex-wrap items-center gap-x-4 gap-y-1 text-sm text-surface-700 dark:text-surface-400"
	>
		{#if student.email}
			<a href="mailto:{student.email}" class="hover:underline">{student.email}</a>
		{/if}
		{#if aplusUrl}
			<a
				href={aplusUrl}
				target="_blank"
				rel="external noopener noreferrer"
				class="flex items-center gap-1 hover:text-surface-900-100 hover:underline"
			>
				{m.students_open_in_aplus()}
				<ExternalLink class="size-3.5" aria-hidden="true" />
			</a>
		{/if}
	</div>
	<div class="flex min-h-[1.25rem] items-center">
		{#if points.isPending}
			<SkeletonBar class="h-4 w-56 animate-pulse rounded-full" />
		{:else if points.data}
			<div class="flex flex-wrap items-center gap-1.5 text-xs">
				<span class="text-surface-600 dark:text-surface-500">{m.students_points_label()}</span>
				<span class="font-medium text-surface-900 dark:text-surface-200">
					{formatNumber(points.data.points)}&thinsp;/&thinsp;{formatNumber(points.data.maxPoints)}
				</span>
				{#each points.data.difficulties as entry (entry.difficulty)}
					<AppTooltip text={m.students_points_difficulty({ difficulty: entry.difficulty })}>
						{#snippet trigger(attributes)}
							<span
								{...attributes}
								class={cn(
									'rounded-full bg-surface-200/60 px-2 py-0.5 whitespace-nowrap dark:bg-surface-800/50',
									entry.points === 0
										? 'text-surface-600 dark:text-surface-500'
										: 'text-surface-800 dark:text-surface-300'
								)}
							>
								{entry.difficulty}
								<span class="font-medium">
									{formatNumber(entry.points)}&thinsp;/&thinsp;{formatNumber(entry.maxPoints)}
								</span>
							</span>
						{/snippet}
					</AppTooltip>
				{/each}
			</div>
		{:else if points.isError}
			<div class="text-xs text-surface-600 dark:text-surface-500">
				{m.students_points_unavailable()}
			</div>
		{/if}
	</div>
</div>
