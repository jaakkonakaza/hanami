<script lang="ts">
	import Alert from '$lib/components/Alert.svelte';
	import ConfirmDialog from '$lib/components/ConfirmDialog.svelte';
	import { localized } from '$lib/grading/rubric';
	import type { RubricConflict } from './assessment-state.svelte';
	import { m } from '$lib/paraglide/messages';
	import { btnPrimary } from '$lib/utils/tailwind';

	let {
		conflict,
		lang,
		isTeacher,
		onreload,
		onrebase
	}: {
		conflict: RubricConflict;
		lang: string;
		isTeacher: boolean;
		onreload: () => void;
		onrebase: () => void;
	} = $props();

	let reviewOpen = $state(false);
	let reviewButton = $state<HTMLButtonElement | null>(null);

	const rebase = $derived(conflict.kind === 'draft-outdated' ? conflict : null);
	const body = $derived(
		rebase === null
			? m.grading_rubric_conflict_body_stale()
			: isTeacher
				? m.grading_rubric_conflict_body_teacher()
				: m.grading_rubric_conflict_body_assistant()
	);
	const removedCategoryNames = $derived(
		(rebase?.removedCategories ?? [])
			.map((title) => localized(title, lang))
			.filter(Boolean)
			.join(', ')
	);

	const revisionLabel = (revision: number | null): string =>
		revision === null ? '?' : String(revision);
</script>

<Alert tone="warning" class="shadow-lg">
	<div class="flex flex-wrap items-center justify-between gap-3">
		<div>
			<p class="font-medium">{m.grading_rubric_conflict_title()}</p>
			<p>{body}</p>
		</div>
		<div class="flex flex-wrap gap-2">
			<button type="button" class="btn preset-tonal btn-sm" onclick={onreload}>
				{m.revision_conflict_reload()}
			</button>
			{#if isTeacher && rebase}
				<button
					bind:this={reviewButton}
					type="button"
					class={`${btnPrimary} btn-sm`}
					onclick={() => (reviewOpen = true)}
				>
					{m.grading_rubric_conflict_review()}
				</button>
			{/if}
		</div>
	</div>
</Alert>

{#if reviewOpen && rebase}
	<ConfirmDialog
		title={m.grading_rubric_conflict_dialog_title()}
		description={m.grading_rubric_conflict_dialog_description()}
		confirmLabel={m.grading_rubric_conflict_confirm()}
		returnFocus={reviewButton}
		onconfirm={onrebase}
		onclose={() => (reviewOpen = false)}
	>
		<div class="space-y-2 text-sm text-surface-700-300">
			<p>
				{m.grading_rubric_conflict_revisions({
					previous: revisionLabel(rebase.previousRevision),
					current: revisionLabel(rebase.currentRevision)
				})}
			</p>
			<ul class="list-disc space-y-1 pl-5">
				{#if removedCategoryNames}
					<li>
						{m.grading_rubric_conflict_removed_categories({
							categories: removedCategoryNames
						})}
					</li>
				{/if}
				{#if rebase.detachedPhraseCount > 0}
					<li>
						{m.grading_rubric_conflict_detached_phrases({
							count: rebase.detachedPhraseCount
						})}
					</li>
				{/if}
				{#if rebase.uncategorizedAnnotationCount > 0}
					<li>
						{m.grading_rubric_conflict_uncategorized_annotations({
							count: rebase.uncategorizedAnnotationCount
						})}
					</li>
				{/if}
				{#if rebase.clearedRatingCount > 0}
					<li>
						{m.grading_rubric_conflict_cleared_ratings({
							count: rebase.clearedRatingCount
						})}
					</li>
				{/if}
				{#if rebase.clearedScoreCount > 0}
					<li>
						{m.grading_rubric_conflict_cleared_scores({
							count: rebase.clearedScoreCount
						})}
					</li>
				{/if}
			</ul>
		</div>
	</ConfirmDialog>
{/if}
