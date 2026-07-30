<script lang="ts">
	import CodeBlock from '$lib/files/CodeBlock.svelte';
	import FileCardShell from '$lib/files/FileCardShell.svelte';
	import FilePreviewBody from '$lib/files/FilePreviewBody.svelte';
	import PointBadge from '$lib/aplus/PointBadge.svelte';
	import TonePicker from '$lib/annotations/TonePicker.svelte';
	import CommentBadge from '$lib/annotations/CommentBadge.svelte';
	import type { OpenFileView, ReviewState } from '$lib/review/review-state.svelte';
	import {
		annotationId,
		categoryId,
		setCategoryId,
		setTone,
		tone,
		type Annotation,
		type SourceRegion
	} from '$lib/annotations/annotations';
	import type { Rubric } from '$lib/grading/rubric-model';
	import { localized } from '$lib/grading/rubric';
	import { m } from '$lib/paraglide/messages';
	import { getOptionalAnnotationNavigation } from '$lib/annotations/annotation-navigation.svelte';
	import { revealNearViewport } from '$lib/files/reveal-near-viewport';
	import { untrack } from 'svelte';

	const CODE_LINES_PER_BATCH = 8;

	let {
		review,
		view,
		rubric,
		lang,
		readonly,
		showPoints = false,
		activeCategoryId,
		externalCategoryId = null,
		onSelectionChange,
		onSelectPhrase,
		onShow,
		loadImmediately = false
	}: {
		review: ReviewState;
		view: OpenFileView;
		rubric: Rubric;
		lang: string;
		readonly: boolean;
		showPoints?: boolean;
		activeCategoryId: string | null;
		externalCategoryId?: string | null;
		onSelectionChange?: (selection: SourceRegion | null) => void;
		onSelectPhrase: () => void;
		onShow?: () => void;
		loadImmediately?: boolean;
	} = $props();

	const commentCount = $derived(review.categoryAnnotationCount(view.key, activeCategoryId));
	const navigation = getOptionalAnnotationNavigation();
	const externalAnnotationIds = $derived(
		externalCategoryId === null
			? new Set<string>()
			: new Set(
					review
						.annotationsFor(view.key)
						.filter((annotation) => categoryId(annotation) === externalCategoryId)
						.map(annotationId)
				)
	);
	$effect(() => {
		const cleanups =
			navigation === null
				? []
				: [...externalAnnotationIds].map((id) =>
						navigation.registerSourceActivator(id, () => {
							reveal();
						})
					);
		return () => cleanups.forEach((cleanup) => cleanup());
	});

	let collapsed = $state(false);
	// Latched at init: the active card server-renders its preloaded code in full, every other
	// card waits for the viewport observer, and a later active-card change must not tear down
	// an already rendered code block by flipping its batch size.
	const eagerRender = untrack(() => loadImmediately);
	let renderBody = $state(eagerRender);
	let pendingAnnotationFocus = $state<string | null>(null);
	let codeRenderComplete = $state(false);
	let codeBlock = $state<CodeBlock | undefined>();

	function requestAndRender() {
		renderBody = true;
		const cached = untrack(() => review.cache.get(view.key));
		if (cached === undefined || cached === 'error') onShow?.();
	}

	function onCodeRenderComplete() {
		codeRenderComplete = true;
		if (pendingAnnotationFocus === null) return;
		codeBlock?.focusAnnotation(pendingAnnotationFocus);
		pendingAnnotationFocus = null;
	}

	function watchViewport(node: HTMLElement) {
		return revealNearViewport(node, requestAndRender, { immediate: loadImmediately });
	}

	export function clearSelection(): void {
		codeBlock?.clearSelection();
	}
	export function reveal(): void {
		collapsed = false;
		requestAndRender();
	}
	export function appendToAnnotation(annotationId: string, html: string): boolean {
		return codeBlock?.appendToAnnotation(annotationId, html) ?? false;
	}
	export function focusAnnotation(annotationId: string): void {
		reveal();
		if (codeRenderComplete) {
			codeBlock?.focusAnnotation(annotationId);
			return;
		}
		pendingAnnotationFocus = annotationId;
	}
</script>

{#snippet categoryChip(annotation: Annotation)}
	<div
		class="flex items-center gap-1.5 border-t border-surface-300-700 bg-surface-100-900 px-2 py-1 text-xs font-medium text-surface-600-400"
	>
		<TonePicker
			value={tone(annotation)}
			disabled={readonly}
			onchange={(value) => setTone(annotation, value)}
			class="rounded-full focus-visible:outline-2 focus-visible:outline-focus-ring"
		/>
		{m.pages_category_chip()}
		<select
			aria-label={m.pages_category_chip()}
			value={categoryId(annotation) ?? ''}
			onchange={(e) => {
				setCategoryId(annotation, e.currentTarget.value || null);
			}}
			disabled={readonly}
			class="min-w-0 rounded border border-surface-300-700 bg-surface-50-950 px-1 py-0.5 text-xs font-normal normal-case dark:text-surface-200"
		>
			<option value="">{m.grading_queue_no_category()}</option>
			{#each rubric.categories as category (category.id)}
				<option value={category.id}>{localized(category.title, lang)}</option>
			{/each}
		</select>
	</div>
{/snippet}

<div {@attach watchViewport}>
	<FileCardShell
		id={view.key}
		filename={view.fileData?.filename ?? view.baseId.split('/').at(-1) ?? ''}
		{collapsed}
		onToggleCollapse={() => {
			collapsed = !collapsed;
			if (!collapsed) requestAndRender();
		}}
		loading={renderBody && view.state === 'loading'}
		deferred={!renderBody}
		headerClass="top-0"
	>
		{#snippet afterTitle()}
			{#if showPoints && view.fileData}
				<PointBadge points={view.fileData.points} maxPoints={view.fileData.maxPoints} />
			{/if}
		{/snippet}
		{#snippet actions()}
			{#if commentCount > 0}
				<CommentBadge count={commentCount} />
			{/if}
		{/snippet}
		{#snippet body()}
			{#if view.state === 'ready' && view.fileData}
				<FilePreviewBody
					kind={view.fileData.kind}
					filename={view.fileData.filename}
					image={view.fileData.image}
					download={view.fileData.download}
				>
					<CodeBlock
						bind:this={codeBlock}
						lines={view.fileData.code}
						fileKey={view.key}
						renderBatchSize={loadImmediately ? undefined : CODE_LINES_PER_BATCH}
						onRenderComplete={onCodeRenderComplete}
						annotatable={!readonly}
						annotationDefaults={() =>
							activeCategoryId !== null ? { categoryId: activeCategoryId } : {}}
						annotationExtra={categoryChip}
						{onSelectionChange}
						{onSelectPhrase}
						bind:annotations={
							() => review.annotationsFor(view.key),
							(value) => review.setAnnotationsFor(view.key, value)
						}
						onAnnotationsChange={() => review.annotationsChanged(view.key)}
						onAnnotationContentChange={(id, content) =>
							review.setAnnotationContent(view.key, id, content)}
						onAnnotationStaffOnlyChange={(id, staffOnly) =>
							review.setAnnotationStaffOnly(view.key, id, staffOnly)}
						{externalAnnotationIds}
						onAnnotationActivate={(id) => void navigation?.revealRailEntry(id, { focus: true })}
					/>
				</FilePreviewBody>
			{:else if view.state === 'error'}
				<div class="p-4 text-sm text-error-700 dark:text-error-400">
					{m.review_file_load_error()}
				</div>
			{:else}
				<div class="p-4 text-sm text-surface-600-400">
					{m.review_no_submission()}
				</div>
			{/if}
		{/snippet}
	</FileCardShell>
</div>
