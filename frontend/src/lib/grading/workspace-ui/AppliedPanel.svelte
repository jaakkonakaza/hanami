<script lang="ts">
	import Trash2Icon from '@lucide/svelte/icons/trash-2';
	import LazyEditor from '$lib/editor/LazyEditor.svelte';
	import TonePicker from '$lib/annotations/TonePicker.svelte';
	import type { GradeScale, Rubric, RubricCategory, RubricColumn } from '$lib/grading/rubric-model';
	import { parseFileKey } from '$lib/submissions/model/file-ref';
	import {
		annotationId,
		categoryId as annotationCategoryId,
		contentHtml,
		isEmptyAnnotation,
		tone as annotationTone,
		startLine
	} from '$lib/annotations/annotations';
	import {
		categoryPoints,
		categoryScoreMax,
		levelPoints,
		localized,
		snapGradeToScale,
		type CategorySelection
	} from '$lib/grading/rubric';
	import { toneStyles } from '$lib/annotations/tone';
	import { cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';
	import type { ApplyController } from './apply-controller.svelte';
	import type { AssessmentState } from './assessment-state.svelte';
	import CategoryStatusIcon from './CategoryStatusIcon.svelte';
	import RichTextField from './RichTextField.svelte';
	import { categoryDone } from './steps';
	import SanitizedHtml from '$lib/html/SanitizedHtml.svelte';
	import { sanitizeEditorHtml } from '$lib/html/sanitized-html';
	import { formatNumber, parseOptionalPoints } from '$lib/utils/number';
	import Comment from '$lib/annotations/Comment.svelte';
	import { ANNOTATION_TONES } from '$lib/annotations/tone';
	import { getOptionalAnnotationNavigation } from '$lib/annotations/annotation-navigation.svelte';
	import type { Annotation } from '$lib/annotations/annotations';
	import { onDestroy } from 'svelte';
	import { AnnotationRailEditorController } from '$lib/annotations/annotation-editor-focus';

	let {
		category,
		rubric,
		astate,
		controller,
		lang,
		columns = [],
		justAppliedId = null,
		editCodeComments = false,
		onJumpToAnnotation
	}: {
		category: RubricCategory;
		rubric: Rubric;
		astate: AssessmentState;
		controller: ApplyController;
		lang: string;
		columns?: RubricColumn[];
		/** ID of the most recently applied item or annotation. Its row flashes once. */
		justAppliedId?: string | null;
		editCodeComments?: boolean;
		onJumpToAnnotation: (fileKey: string, annotationId: string) => void;
	} = $props();

	const selection = $derived(astate.selections[category.id]);
	const selectionMaximum = $derived(categoryScoreMax(rubric, category));
	const done = $derived(categoryDone(rubric, category, selection, astate.fileAnnotations));
	const navigation = getOptionalAnnotationNavigation();
	const railEditors = new AnnotationRailEditorController((id) =>
		visibleRows.some((row) => row.id === id)
	);

	/** Document keys are trusted, but a corrupt one must not take down the whole category panel. */
	const safeParseKey = (key: string) => {
		try {
			return parseFileKey(key);
		} catch {
			return null;
		}
	};

	const annotationRows = $derived.by(() => {
		const rows: {
			fileKey: string;
			filename: string;
			id: string;
			line: number;
			html: string;
			tone: ReturnType<typeof annotationTone>;
			annotation: Annotation;
		}[] = [];
		for (const [fileKey, annotations] of Object.entries(astate.fileAnnotations)) {
			const ref = safeParseKey(fileKey);
			if (!ref) continue;
			for (const annotation of annotations) {
				if (annotationCategoryId(annotation) !== category.id) continue;
				rows.push({
					fileKey,
					filename: ref.filename,
					id: annotationId(annotation),
					line: startLine(annotation),
					html: contentHtml(annotation),
					tone: annotationTone(annotation),
					annotation
				});
			}
		}
		return rows.sort((a, b) => a.filename.localeCompare(b.filename) || a.line - b.line);
	});

	/** Empty annotations are placeholders CodeBlock creates for a comment being written. They are
	 *  rows only in rail-editing mode, where the placeholder is the editor the grader types into. */
	const visibleRows = $derived(
		editCodeComments
			? annotationRows
			: annotationRows.filter((row) => !isEmptyAnnotation(row.annotation))
	);

	function railEntryAttachment(node: HTMLElement, id: string) {
		return navigation?.registerRailEntry(id, {
			reveal: () => node.scrollIntoView({ block: 'nearest' }),
			focus: () => {
				node.focus({ preventScroll: true });
				railEditors.focus(id);
			}
		});
	}

	function removeAnnotation(fileKey: string, id: string): void {
		railEditors.forget(id);
		controller.removeAnnotation(fileKey, id);
	}

	function onRailFocusOut(
		event: FocusEvent,
		row: { fileKey: string; id: string; annotation: Annotation }
	): void {
		railEditors.handleFocusOut(
			event,
			row.id,
			() => {
				const annotation = astate.fileAnnotations[row.fileKey]?.find(
					(candidate) => annotationId(candidate) === row.id
				);
				return annotation ? isEmptyAnnotation(annotation) : false;
			},
			() => removeAnnotation(row.fileKey, row.id)
		);
	}

	const appliedCount = $derived(
		annotationRows.filter((row) => !isEmptyAnnotation(row.annotation)).length +
			(selection?.items.length ?? 0)
	);
	const hasAppliedRows = $derived(visibleRows.length > 0 || (selection?.items.length ?? 0) > 0);

	onDestroy(() => {
		railEditors.dispose();
	});
	const orderedLevels = $derived(
		columns.length > 0
			? columns.flatMap((column) => {
					const level = category.levels?.find((candidate) => candidate.columnId === column.id);
					return level ? [{ column, level }] : [];
				})
			: (category.levels ?? []).map((level) => ({
					column: { id: level.columnId, title: {}, fraction: 0 },
					level
				}))
	);

	function applyGrade(selection: CategorySelection, grade: number | null): void {
		selection.grade = grade;
		selection.ratingId = null;
		selection.rating = null;
		selection.pointsOverride = null;
	}

	function sliderFloor(scale: GradeScale): number {
		return scale.max % (scale.step > 0 ? scale.step : 1);
	}
</script>

<div class="space-y-4">
	<div class="flex items-center justify-between gap-2">
		<h2 class="min-w-0 truncate font-semibold dark:text-surface-100">
			{localized(category.title, lang)}
		</h2>
		<CategoryStatusIcon {done} size="size-4" />
	</div>

	<section class="space-y-1">
		<h3 class="text-sm font-medium dark:text-surface-200">
			{m.pages_applied_title()} ({formatNumber(appliedCount)})
		</h3>
		{#if !hasAppliedRows}
			<p class="text-xs text-surface-600-400">{m.pages_applied_empty()}</p>
		{:else}
			<ul class="space-y-1">
				{#each visibleRows as row (row.id)}
					<li
						tabindex="-1"
						data-grading-annotation={row.id}
						class={cn(
							'overflow-hidden rounded-lg border',
							toneStyles[row.tone].border,
							justAppliedId === row.id && 'animate-applied-flash'
						)}
						{@attach (node) => railEntryAttachment(node, row.id)}
						onfocusin={() => void navigation?.revealSource(row.id)}
						onfocusout={(event) => onRailFocusOut(event, row)}
					>
						{#if editCodeComments}
							<p class="px-2 pt-2 font-mono text-xs text-primary-950-50">
								{row.filename}:{row.line}
							</p>
							<Comment
								annotation={row.annotation}
								registerEditor={(getEditor) => railEditors.register(row.id, getEditor)}
								deleteComment={() => removeAnnotation(row.fileKey, row.id)}
								allowStaffOnly
								onContentChange={(content) =>
									controller.setAnnotationContent(row.fileKey, row.id, content)}
								onStaffOnlyChange={(staffOnly) =>
									controller.setAnnotationStaffOnly(row.fileKey, row.id, staffOnly)}
								toneChoices={ANNOTATION_TONES}
								onToneChange={(tone) => controller.setAnnotationTone(row.fileKey, row.id, tone)}
							/>
						{:else}
							<div class="relative flex items-start gap-2 p-1.5">
								<button
									type="button"
									onclick={() => onJumpToAnnotation(row.fileKey, row.id)}
									title={m.pages_jump_to_code()}
									aria-label={`${m.pages_jump_to_code()}: ${row.filename}:${row.line}`}
									class="absolute inset-0 rounded-lg hover:bg-surface-100 focus-visible:outline-2 focus-visible:outline-focus-ring dark:hover:bg-surface-800"
								></button>
								<TonePicker
									value={row.tone}
									disabled={astate.readonly}
									onchange={(tone) => controller.setAnnotationTone(row.fileKey, row.id, tone)}
									class="relative z-10 mt-0.5 rounded-full focus-visible:outline-2 focus-visible:outline-focus-ring"
								/>
								<div class="pointer-events-none relative min-w-0 grow px-1 py-0.5">
									<div class="font-mono text-xs text-primary-950 dark:text-primary-300">
										{row.filename}:{row.line}
									</div>
									<div
										class="applied-rich-text tiptap prose prose-sm mt-1 max-w-none text-surface-800-200 dark:prose-invert"
									>
										<SanitizedHtml html={sanitizeEditorHtml(row.html)} />
									</div>
								</div>
								{#if !astate.readonly}
									<button
										type="button"
										onclick={() => removeAnnotation(row.fileKey, row.id)}
										title={m.pages_remove()}
										class="relative z-10 shrink-0 rounded p-1 text-surface-500 hover:bg-surface-100 hover:text-error-700 dark:hover:bg-surface-800"
									>
										<Trash2Icon class="size-3.5" aria-hidden="true" />
										<span class="sr-only">{m.pages_remove()}</span>
									</button>
								{/if}
							</div>
						{/if}
					</li>
				{/each}
				{#each selection?.items ?? [] as item (item.id)}
					<li
						class={cn(
							'overflow-hidden rounded-lg border',
							toneStyles[item.tone].border,
							justAppliedId === item.id && 'animate-applied-flash'
						)}
					>
						<div class="flex items-start gap-2 px-2 pt-1.5">
							<TonePicker
								value={item.tone}
								disabled={astate.readonly}
								onchange={(tone) => controller.setItemTone(category.id, item.id, tone)}
								class="mt-0.5 rounded-full focus-visible:outline-2 focus-visible:outline-focus-ring"
							/>
							<span class="min-w-0 grow text-xs font-medium text-surface-500 dark:text-surface-400">
								{m.pages_applied_general()}
							</span>
							{#if !astate.readonly}
								<button
									type="button"
									onclick={() => controller.removeItem(category.id, item.id)}
									title={m.pages_remove()}
									class="shrink-0 rounded p-1 text-surface-500 hover:bg-surface-100 hover:text-error-700 dark:hover:bg-surface-800"
								>
									<Trash2Icon class="size-3.5" aria-hidden="true" />
									<span class="sr-only">{m.pages_remove()}</span>
								</button>
							{/if}
						</div>
						{#if astate.readonly}
							<div
								class="applied-rich-text tiptap prose prose-sm max-w-none px-2 pt-1 pb-2 text-surface-800-200 dark:prose-invert"
							>
								<SanitizedHtml html={sanitizeEditorHtml(item.content)} />
							</div>
						{:else}
							<LazyEditor
								annotation={item}
								registerEditor={() => {}}
								deleteComment={() => controller.removeItem(category.id, item.id)}
								onContentChange={(content) =>
									controller.setItemContent(category.id, item.id, content)}
								contentClass="px-2! pt-1! pb-2! pr-8!"
							/>
						{/if}
					</li>
				{/each}
			</ul>
		{/if}
	</section>

	{#if selection}
		{#if orderedLevels.length > 0}
			<fieldset class="space-y-2">
				<legend class="text-sm font-medium text-surface-700-300">
					{m.rubrics_matrix_levels()}
				</legend>
				<div class="space-y-2">
					{#each orderedLevels as { column, level } (level.id)}
						<label
							class={cn(
								'flex cursor-pointer gap-3 rounded-xl border p-3',
								selection.ratingId === level.id
									? 'border-primary-500 bg-primary-50-950'
									: 'border-surface-300-700 hover:bg-surface-100 dark:hover:bg-surface-800',
								astate.readonly && 'cursor-default opacity-80'
							)}
						>
							<input
								type="radio"
								name={`rating-${category.id}`}
								value={level.id}
								checked={selection.ratingId === level.id}
								onchange={() => {
									selection.grade = null;
									selection.ratingId = level.id;
									selection.rating = null;
									selection.pointsOverride = null;
								}}
								disabled={astate.readonly}
								class="mt-1 accent-primary-500"
							/>
							<span class="min-w-0 grow">
								<span class="flex items-baseline justify-between gap-3">
									<span class="font-medium dark:text-surface-100">
										{localized(column.title, lang)}
									</span>
									<span class="shrink-0 font-display text-xs text-surface-600-400">
										{#if rubric.aggregation === 'average'}
											{formatNumber(column.fraction)}%
										{:else}
											{formatNumber(levelPoints(rubric, category, level))} / {formatNumber(
												selectionMaximum
											)}
										{/if}
									</span>
								</span>
								<span class="mt-1 block text-sm text-surface-700-300">
									{localized(level.descriptor, lang)}
								</span>
							</span>
						</label>
					{/each}
				</div>
				<label class="mt-3 flex items-center gap-2 text-sm text-surface-700-300">
					{m.grading_queue_override()}
					<input
						type="number"
						min="0"
						max={selectionMaximum}
						step="1"
						value={selection.pointsOverride ?? ''}
						oninput={(event) => {
							selection.pointsOverride = parseOptionalPoints(
								event.currentTarget.value,
								selectionMaximum
							);
						}}
						disabled={astate.readonly}
						class="w-20 rounded border border-surface-300-700 px-2 py-1 dark:bg-surface-900"
					/>
				</label>
			</fieldset>
		{:else if category.gradeScale}
			{@const scale = category.gradeScale}
			<div class="space-y-1.5">
				<label class="flex items-center gap-2 text-sm text-surface-700-300">
					{m.rubric_panel_grade()}
					<input
						type="number"
						min="0"
						max={scale.max}
						step={scale.step}
						value={selection.grade ?? ''}
						placeholder={m.rubric_panel_grade_choose()}
						onchange={(e) => {
							const raw = e.currentTarget.value;
							applyGrade(selection, raw === '' ? null : snapGradeToScale(Number(raw), scale));
							e.currentTarget.value = selection.grade === null ? '' : String(selection.grade);
						}}
						disabled={astate.readonly}
						class="w-20 rounded border border-surface-300-700 px-2 py-1 dark:bg-surface-900"
					/>
					<span class="text-xs text-surface-500">/{formatNumber(scale.max)}</span>
				</label>
				<input
					type="range"
					aria-label={m.rubric_panel_grade()}
					min={sliderFloor(scale)}
					max={scale.max}
					step={scale.step > 0 ? scale.step : 1}
					value={selection.grade ?? sliderFloor(scale)}
					oninput={(e) =>
						applyGrade(selection, snapGradeToScale(Number(e.currentTarget.value), scale))}
					disabled={astate.readonly}
					class="w-full accent-primary-500"
				/>
			</div>
		{:else}
			<div class="space-y-2">
				<div class="flex items-center gap-2 text-sm text-surface-700-300">
					<label class="flex items-center gap-1.5">
						{m.grading_queue_override()}
						<input
							type="number"
							min="0"
							max={category.maxPoints}
							step="1"
							value={selection.pointsOverride ?? ''}
							oninput={(e) => {
								selection.pointsOverride = parseOptionalPoints(
									e.currentTarget.value,
									category.maxPoints
								);
							}}
							disabled={astate.readonly}
							class="w-16 rounded border border-surface-300-700 px-1 py-0.5 dark:bg-surface-900"
						/>
					</label>
					<span class="text-xs text-surface-500">
						{formatNumber(
							categoryPoints(rubric, category, selection, astate.fileAnnotations)
						)}/{formatNumber(category.maxPoints)}
					</span>
				</div>
				<label class="flex items-start gap-2 text-sm text-surface-700-300">
					<input
						type="checkbox"
						checked={selection.reviewed ?? false}
						onchange={(event) => {
							selection.reviewed = event.currentTarget.checked;
						}}
						disabled={astate.readonly}
						class="mt-0.5 accent-primary-500"
					/>
					<span>
						<span class="block font-medium">{m.grading_category_reviewed()}</span>
						<span class="block text-xs text-surface-600-400">
							{m.grading_category_reviewed_hint()}
						</span>
					</span>
				</label>
			</div>
		{/if}

		<RichTextField
			id={`category-comment-${category.id}`}
			label={m.grading_queue_category_comment()}
			bind:value={selection.comment}
			disabled={astate.readonly}
		/>
	{/if}
</div>

<style>
	@keyframes applied-flash {
		0% {
			background-color: var(--color-primary-100);
			border-color: var(--color-primary-400);
		}
		100% {
			background-color: transparent;
		}
	}
	:global(.animate-applied-flash) {
		animation: applied-flash 1.2s ease-out 1;
	}
	:global(.applied-rich-text.tiptap pre) {
		overflow-wrap: anywhere;
		border: 1px solid var(--color-surface-200);
		padding: 0.5rem;
		font-size: 0.75rem;
		line-height: 1.25rem;
		white-space: pre-wrap;
	}
	:global(html[data-mode='dark'] .applied-rich-text.tiptap pre) {
		border-color: var(--color-surface-700);
	}
	@media (prefers-reduced-motion: reduce) {
		:global(.animate-applied-flash) {
			animation: none;
		}
	}
</style>
