<script lang="ts">
	import { goto, invalidate } from '$app/navigation';
	import { getLocale } from '$lib/paraglide/runtime';
	import CopyIcon from '@lucide/svelte/icons/copy';
	import EyeIcon from '@lucide/svelte/icons/eye';
	import MoreHorizontalIcon from '@lucide/svelte/icons/more-horizontal';
	import PencilIcon from '@lucide/svelte/icons/pencil';
	import PlusIcon from '@lucide/svelte/icons/plus';
	import SearchIcon from '@lucide/svelte/icons/search';
	import Trash2Icon from '@lucide/svelte/icons/trash-2';
	import AppMenu from '$lib/components/AppMenu.svelte';
	import AppMenuItem from '$lib/components/AppMenuItem.svelte';
	import ConfirmDialog from '$lib/components/ConfirmDialog.svelte';
	import EmptyState from '$lib/components/EmptyState.svelte';
	import SingleSelectCombobox from '$lib/components/SingleSelectCombobox.svelte';
	import { m } from '$lib/paraglide/messages';
	import { canOpenRoute } from '$lib/auth/course-role';
	import { rubricListLoadKey } from '$lib/navigation/load-keys';
	import { btnPrimary, cn } from '$lib/utils/tailwind';
	import { pageTitle } from '$lib/utils/page-title';
	import { APP_TIME_ZONE } from '$lib/utils/date';
	import { getToastState } from '$lib/stores/toast.svelte';
	import { deleteRubric, duplicateRubric } from '$lib/grading/rubrics.remote';
	import type { ExerciseOption, RubricSummary, RubricType } from '$lib/grading/rubric-model';
	import { rubricExerciseMaximumValid } from '$lib/grading/rubric-model';

	type RubricListPageData = {
		course: {
			id: number;
			slug: string;
			name: string;
			role: 'STUDENT' | 'ASSISTANT' | 'TEACHER';
		} | null;
		rubrics: RubricSummary[];
		exercises: ExerciseOption[];
	};

	let { data }: { data: RubricListPageData } = $props();
	const toast = getToastState();

	const locale = getLocale();
	const courseId = $derived(data.course?.id ?? 0);
	const slug = $derived(data.course?.slug ?? '');
	const isTeacher = $derived(data.course?.role === 'TEACHER');
	const canOpenRubric = $derived(
		canOpenRoute(data.course, '/[courseCode=courseCode]/grading/rubrics/[exerciseId=id]')
	);
	const title = $derived(pageTitle(m.rubrics_title(), data.course?.name));
	const exerciseById = $derived(new Map(data.exercises.map((exercise) => [exercise.id, exercise])));
	const rubrics = $derived(data.rubrics);

	function exerciseLabel(exerciseId: number): string {
		const exercise = exerciseById.get(exerciseId);
		if (!exercise) return m.rubrics_unknown_exercise({ id: exerciseId });
		const week = exercise.weekName[locale] ?? exercise.weekName.en;
		const name = exercise.name[locale] ?? exercise.name.en;
		return `${week} / ${name}`;
	}

	function typeLabel(type: RubricType): string {
		switch (type) {
			case 'matrix':
				return m.rubrics_type_matrix();
			case 'points':
				return m.rubrics_type_points();
			case 'scale':
				return m.rubrics_type_scale();
		}
	}

	// An exercise without a positive maximum cannot hold a saveable rubric, so it never appears
	// in the picker.
	const availableExercises = $derived.by(() => {
		const taken = new Set(rubrics.map((rubric) => rubric.exerciseId));
		return data.exercises.filter(
			(exercise) => !taken.has(exercise.id) && rubricExerciseMaximumValid(exercise.maxPoints)
		);
	});
	const exerciseOptions = $derived(
		availableExercises.map((exercise) => ({
			value: String(exercise.id),
			label: exerciseLabel(exercise.id)
		}))
	);

	let selectedExerciseId = $state('');
	let query = $state('');
	let duplicatingFrom = $state<number | null>(null);
	let duplicateTargetId = $state('');
	let duplicating = $state(false);
	let duplicateError = $state('');
	let confirmingDeleteId = $state<number | null>(null);
	let deleting = $state(false);
	let deleteReturnFocus = $state<HTMLButtonElement | null>(null);
	const filteredRubrics = $derived(
		rubrics.filter((rubric) =>
			`${rubric.title} ${exerciseLabel(rubric.exerciseId)}`
				.toLowerCase()
				.includes(query.trim().toLowerCase())
		)
	);

	function createRubric() {
		if (selectedExerciseId) void goto(`/${slug}/grading/rubrics/${selectedExerciseId}`);
	}

	function openDelete(exerciseId: number) {
		queueMicrotask(() => {
			deleteReturnFocus =
				document.activeElement instanceof HTMLButtonElement ? document.activeElement : null;
			confirmingDeleteId = exerciseId;
		});
	}

	async function removeRubric(exerciseId: number) {
		const revision = rubrics.find((rubric) => rubric.exerciseId === exerciseId)?.revision;
		if (revision === undefined) return;
		deleting = true;
		try {
			const result = await deleteRubric({ courseId, exerciseId, revision });
			if (!result.ok) {
				toast.error(m.rubrics_delete_failed(), result.detail);
				return;
			}
			await invalidate(rubricListLoadKey(courseId));
		} catch {
			toast.error(m.rubrics_delete_failed());
		} finally {
			deleting = false;
			confirmingDeleteId = null;
		}
	}

	function openDuplicate(exerciseId: number) {
		duplicatingFrom = duplicatingFrom === exerciseId ? null : exerciseId;
		duplicateTargetId = '';
		duplicateError = '';
	}

	async function confirmDuplicate() {
		if (duplicatingFrom === null || !duplicateTargetId) return;
		duplicating = true;
		duplicateError = '';
		try {
			const result = await duplicateRubric({
				courseId,
				fromExerciseId: duplicatingFrom,
				toExerciseId: Number(duplicateTargetId)
			});
			if (result.ok) {
				await goto(`/${slug}/grading/rubrics/${duplicateTargetId}`);
			} else {
				duplicateError = result.detail;
			}
		} catch {
			duplicateError = m.common_save_failed();
		} finally {
			duplicating = false;
		}
	}
</script>

<svelte:head>
	<title>{title}</title>
</svelte:head>

<div class="mx-auto w-full max-w-6xl space-y-8 p-4 text-surface-900-100 md:p-8">
	<h2 class="sr-only">{m.rubrics_title()}</h2>

	{#if !isTeacher}
		<p class="text-sm text-surface-600-400">{m.rubrics_read_only()}</p>
	{/if}

	{#if isTeacher && availableExercises.length > 0}
		<section
			class="grid items-end gap-3 rounded-xl border border-surface-300-700 p-4 sm:grid-cols-[minmax(0,1fr)_auto]"
		>
			<SingleSelectCombobox
				label={m.rubrics_new_title()}
				placeholder={m.rubrics_pick_exercise()}
				options={exerciseOptions}
				value={selectedExerciseId}
				onchange={(value) => (selectedExerciseId = value)}
			/>
			<button
				type="button"
				onclick={createRubric}
				disabled={!selectedExerciseId}
				class={cn(btnPrimary, 'h-10')}
			>
				<PlusIcon class="size-4" />
				{m.rubrics_create()}
			</button>
		</section>
	{:else if isTeacher && data.exercises.length > 0}
		<p class="text-sm text-surface-600-400">{m.rubrics_all_exercises_have_rubrics()}</p>
	{/if}

	{#if rubrics.length === 0}
		<EmptyState body={m.rubrics_none()} />
	{:else}
		<label class="relative block">
			<span class="sr-only">{m.rubrics_search()}</span>
			<SearchIcon
				class="text-surface-500-400 pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2"
			/>
			<input
				bind:value={query}
				type="search"
				placeholder={m.rubrics_search()}
				class="input bg-surface-50-950 py-2 pr-3 pl-9 text-sm"
			/>
		</label>

		{#if filteredRubrics.length === 0}
			<EmptyState body={m.rubrics_no_matching()} />
		{:else}
			<ul
				class="divide-y divide-surface-300-700 overflow-hidden rounded-xl border border-surface-300-700"
			>
				{#each filteredRubrics as rubric (rubric.exerciseId)}
					<li class="p-4">
						<div class="flex items-center gap-3">
							<div class="min-w-0 flex-1">
								<div class="truncate font-medium dark:text-surface-100">
									{rubric.title || m.rubrics_untitled()}
								</div>
								<div class="truncate text-sm text-surface-600-400">
									{exerciseLabel(rubric.exerciseId)}
								</div>
								<div
									class="text-surface-500-400 mt-1 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs"
								>
									<span
										class="rounded-full bg-surface-200-800 px-2 py-0.5 font-medium text-surface-700-300"
									>
										{typeLabel(rubric.type)}
									</span>
									<span>
										{m.rubrics_max_total({ points: rubric.maxTotal })} · {m.rubrics_updated({
											date: rubric.updatedAtMillis,
											timeZone: APP_TIME_ZONE
										})}
									</span>
								</div>
							</div>
							{#if canOpenRubric}
								<a
									href={`/${slug}/grading/rubrics/${rubric.exerciseId}`}
									class="btn preset-outlined-surface-300-700 btn-sm"
								>
									{#if isTeacher}
										<PencilIcon class="size-4" />
										<span class="max-sm:sr-only">{m.rubrics_edit()}</span>
									{:else}
										<EyeIcon class="size-4" />
										<span class="max-sm:sr-only">{m.rubrics_view()}</span>
									{/if}
								</a>
							{/if}
							{#if isTeacher}
								<AppMenu
									triggerTitle={m.pages_more_actions()}
									triggerClass="touch-target btn-icon preset-outlined-surface-300-700 btn-icon-sm"
									contentClass="w-40 p-1"
								>
									{#snippet trigger()}<MoreHorizontalIcon class="size-4" />{/snippet}
									<AppMenuItem
										onclick={() => openDuplicate(rubric.exerciseId)}
										class="flex items-center gap-2"
									>
										<CopyIcon class="size-4" />
										{m.rubrics_duplicate()}
									</AppMenuItem>
									<AppMenuItem
										onclick={() => openDelete(rubric.exerciseId)}
										danger
										class="flex items-center gap-2"
									>
										<Trash2Icon class="size-4" />
										{m.common_delete()}
									</AppMenuItem>
								</AppMenu>
							{/if}
						</div>

						{#if duplicatingFrom === rubric.exerciseId}
							<div
								class="mt-4 grid items-end gap-3 border-t border-surface-300-700 pt-4 sm:grid-cols-[minmax(0,1fr)_auto]"
							>
								<SingleSelectCombobox
									label={m.rubrics_duplicate_to()}
									placeholder={m.rubrics_pick_exercise()}
									options={exerciseOptions}
									value={duplicateTargetId}
									onchange={(value) => (duplicateTargetId = value)}
								/>
								<button
									type="button"
									onclick={confirmDuplicate}
									disabled={!duplicateTargetId || duplicating}
									class={cn(btnPrimary, 'h-10')}
								>
									<CopyIcon class="size-4" />
									{m.rubrics_duplicate_confirm()}
								</button>
							</div>
							{#if duplicateError}<p class="mt-2 text-sm text-error-700 dark:text-error-400">
									{duplicateError}
								</p>{/if}
						{/if}
					</li>
				{/each}
			</ul>
		{/if}
	{/if}
</div>

{#if confirmingDeleteId !== null}
	{@const deleteExerciseId = confirmingDeleteId}
	<ConfirmDialog
		title={m.common_delete()}
		description={m.rubrics_delete_confirm()}
		confirmLabel={m.common_delete()}
		danger
		busy={deleting}
		returnFocus={deleteReturnFocus}
		onconfirm={() => void removeRubric(deleteExerciseId)}
		onclose={() => (confirmingDeleteId = null)}
	/>
{/if}
