<script lang="ts">
	import { Popover, Portal } from '@skeletonlabs/skeleton-svelte';
	import TriangleAlertIcon from '@lucide/svelte/icons/triangle-alert';
	import { floatingSurfaceClass } from '$lib/components/floating-surface';
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import { parseFileKey, type FileRef } from '$lib/submissions/model/file-ref';
	import { m } from '$lib/paraglide/messages';
	import { formatFullDateTime } from '$lib/utils/date';
	import { cn } from '$lib/utils/tailwind';

	let { review, open = $bindable(false) }: { review: ReviewState; open?: boolean } = $props();

	type OrphanRow = {
		key: string;
		ref: FileRef;
		count: number;
		versionLabel: string | null;
	};

	const rows = $derived.by((): OrphanRow[] => {
		const result: OrphanRow[] = [];
		for (const key of review.orphanedAnnotationKeys) {
			let ref: FileRef;
			try {
				ref = parseFileKey(key);
			} catch {
				continue;
			}
			const version = review
				.versionsFor(ref)
				.find(
					(candidate) =>
						candidate.exerciseId === ref.exerciseId && candidate.submissionId === ref.submissionId
				);
			const versionLabel = version ? formatFullDateTime(version.submissionTime, review.lang) : null;
			result.push({ key, ref, count: review.annotationCount(key), versionLabel });
		}
		return result;
	});

	const count = $derived(rows.reduce((total, row) => total + row.count, 0));

	function restore(row: OrphanRow) {
		const block = review.addFileBlock(row.ref);
		if (block) review.prefetch([block.ref]);
	}
</script>

{#if count > 0}
	<div class="flex justify-end">
		<Popover
			{open}
			onOpenChange={(details) => {
				open = details.open;
			}}
		>
			<Popover.Trigger class="btn min-w-0 rounded-full preset-tonal-warning btn-xs">
				<TriangleAlertIcon class="size-3.5 shrink-0" aria-hidden="true" />
				<span class="truncate">{m.composer_orphan_chip({ count })}</span>
			</Popover.Trigger>
			<Portal>
				<Popover.Positioner class="z-50!">
					<Popover.Content
						aria-label={m.composer_orphan_title()}
						class={cn(
							floatingSurfaceClass,
							'max-h-80 w-96 max-w-[calc(100vw-2rem)] space-y-1 overflow-y-auto p-3'
						)}
					>
						<p class="pb-1 text-sm font-medium dark:text-surface-100">
							{m.composer_orphan_title()}
						</p>
						{#each rows as row (row.key)}
							<div
								class="flex items-center gap-2 rounded-md border border-surface-300-700 px-2 py-1.5 text-sm"
							>
								<span class="min-w-0 flex-1">
									<span class="block truncate font-medium dark:text-surface-100">
										{row.ref.filename}
									</span>
									<span class="block truncate text-xs text-surface-800-200">
										{#if row.versionLabel}{row.versionLabel} ·
										{/if}{m.code_tree_comment_count({
											count: row.count
										})}
									</span>
								</span>
								<button
									type="button"
									onclick={() => restore(row)}
									class="btn shrink-0 preset-outlined-primary-500 btn-xs"
								>
									{m.composer_orphan_restore()}
								</button>
								<button
									type="button"
									onclick={() => review.deleteAnnotationsFor(row.key)}
									class="btn shrink-0 preset-outlined-error-500 btn-xs"
								>
									{m.composer_orphan_delete()}
								</button>
							</div>
						{/each}
					</Popover.Content>
				</Popover.Positioner>
			</Portal>
		</Popover>
	</div>
{/if}
