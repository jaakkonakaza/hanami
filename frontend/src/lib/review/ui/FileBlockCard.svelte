<script lang="ts">
	import CodeBlock from '$lib/files/CodeBlock.svelte';
	import FileCardShell from '$lib/files/FileCardShell.svelte';
	import FilePreviewBody from '$lib/files/FilePreviewBody.svelte';
	import AssignmentLink from '$lib/aplus/AssignmentLink.svelte';
	import CommentBadge from '$lib/annotations/CommentBadge.svelte';
	import PointBadge from '$lib/aplus/PointBadge.svelte';
	import SubmissionTags from '$lib/aplus/SubmissionTags.svelte';
	import AppMenu from '$lib/components/AppMenu.svelte';
	import AppMenuItem from '$lib/components/AppMenuItem.svelte';
	import VersionSwitch from './VersionSwitch.svelte';
	import AplusFeedbackDialog from '$lib/aplus/AplusFeedbackDialog.svelte';
	import type { ReviewState, FileBlockView } from '$lib/review/review-state.svelte';
	import { annotationId, endLine, type Annotation } from '$lib/annotations/annotations';
	import { getToastState } from '$lib/stores/toast.svelte';
	import ArrowDownIcon from '@lucide/svelte/icons/arrow-down';
	import ArrowUpIcon from '@lucide/svelte/icons/arrow-up';
	import EllipsisVerticalIcon from '@lucide/svelte/icons/ellipsis-vertical';
	import ExternalLinkIcon from '@lucide/svelte/icons/external-link';
	import FolderTreeIcon from '@lucide/svelte/icons/folder-tree';
	import GripVerticalIcon from '@lucide/svelte/icons/grip-vertical';
	import LinkIcon from '@lucide/svelte/icons/link';
	import MessageSquareTextIcon from '@lucide/svelte/icons/message-square-text';
	import Trash2Icon from '@lucide/svelte/icons/trash-2';
	import { ANNOTATION_TONES } from '$lib/annotations/tone';
	import { m } from '$lib/paraglide/messages';

	let {
		review,
		view,
		collapsed,
		highlight,
		canMoveUp,
		canMoveDown,
		onToggleCollapse,
		onMoveUp,
		onMoveDown,
		onRemove,
		onRevealInTree,
		onAddVersion,
		onNavigateUp,
		onNavigateDown,
		commentsExternal,
		highlightedAnnotationId,
		onAnnotationActivate
	}: {
		review: ReviewState;
		view: FileBlockView;
		collapsed: boolean;
		highlight: boolean;
		canMoveUp: boolean;
		canMoveDown: boolean;
		onToggleCollapse: () => void;
		onMoveUp: () => void;
		onMoveDown: () => void;
		onRemove: () => void;
		onRevealInTree: () => void;
		onAddVersion: (exerciseId: number, submissionId: number) => void;
		/** ArrowUp on the focused header: go to the previous code file. */
		onNavigateUp?: () => void;
		/** ArrowDown past this block's content: go to the next code file. */
		onNavigateDown?: () => void;
		commentsExternal?: boolean;
		highlightedAnnotationId?: string | null;
		onAnnotationActivate?: (id: string) => void;
	} = $props();
	const toast = getToastState();

	let headerEl = $state<HTMLElement | null>(null);
	let codeBlock = $state<{ focusCode: (edge: 'first' | 'last') => void } | null>(null);
	let feedbackOpen = $state(false);

	const commentCount = $derived(review.annotationCount(view.key));
	const externalAnnotationIds = $derived(
		commentsExternal
			? new Set(
					(review.doc.fileAnnotations[view.key] ?? []).map((annotation) => annotationId(annotation))
				)
			: new Set<string>()
	);
	const skeletonLines = $derived(
		Math.min(
			80,
			Math.max(
				8,
				Math.max(
					...(review.doc.fileAnnotations[view.key] ?? []).map(
						(annotation) => endLine(annotation) + 8
					)
				)
			)
		)
	);

	function onHandleKeydown(event: KeyboardEvent) {
		if (!event.altKey) return;
		if (event.key === 'ArrowUp') {
			event.preventDefault();
			onMoveUp();
		} else if (event.key === 'ArrowDown') {
			event.preventDefault();
			onMoveDown();
		}
	}

	// The header acts as a toolbar: ArrowLeft/Right rove between its controls,
	// ArrowDown drops the caret into this file's code, ArrowUp goes to the
	// previous code file. Reached with ArrowUp from the code's first line.
	export function focusHeader() {
		headerEl?.focus();
	}

	/** BlockList entry point: focus this file's code (falls back to the
	 *  header while the block is collapsed). */
	export function focusCode(edge: 'first' | 'last') {
		if (collapsed || !codeBlock) focusHeader();
		else codeBlock.focusCode(edge);
	}

	function headerControls(): HTMLElement[] {
		return Array.from(
			headerEl?.querySelectorAll<HTMLElement>('button, a[href], [tabindex="0"]') ?? []
		).filter((el) => el.offsetParent !== null);
	}

	function onHeaderKeydown(event: KeyboardEvent) {
		if (event.altKey || event.metaKey || event.ctrlKey || event.shiftKey) return;
		const target = event.target as HTMLElement;
		// Expanded popups (block menu, version list) keep their own key handling
		if (target.closest('[role="menu"], [role="listbox"], [role="dialog"]')) return;
		if (event.key === 'ArrowRight' || event.key === 'ArrowLeft') {
			const controls = headerControls();
			if (controls.length === 0) return;
			event.preventDefault();
			const index = controls.indexOf(target);
			if (index === -1) {
				(event.key === 'ArrowRight' ? controls[0] : controls[controls.length - 1]).focus();
			} else {
				controls[index + (event.key === 'ArrowRight' ? 1 : -1)]?.focus();
			}
		} else if (event.key === 'ArrowDown') {
			event.preventDefault();
			// Collapsed blocks have no code to enter: continue to the next file
			if (!collapsed && codeBlock) codeBlock.focusCode('first');
			else onNavigateDown?.();
		} else if (event.key === 'ArrowUp') {
			event.preventDefault();
			onNavigateUp?.();
		}
	}
	async function copyAnnotationLink(annotation: Annotation) {
		await navigator.clipboard.writeText(
			`${location.origin}${location.pathname}#a-${annotationId(annotation)}`
		);
		toast.success(m.review_link_copied());
	}

	async function copyFileLink() {
		await navigator.clipboard.writeText(
			`${location.origin}${location.pathname}#f-${encodeURIComponent(view.key)}`
		);
		toast.success(m.review_link_copied());
	}
</script>

<FileCardShell
	id={view.key}
	filename={view.block.ref.filename}
	{collapsed}
	{onToggleCollapse}
	loading={view.state === 'loading'}
	{skeletonLines}
	highlighted={highlight}
	headerClass="outline-none focus-visible:ring-2 focus-visible:ring-focus-ring"
	headerAttrs={{
		role: 'toolbar',
		'aria-label': view.block.ref.filename,
		tabindex: -1,
		onkeydown: onHeaderKeydown
	}}
	bind:header={headerEl}
>
	{#snippet beforeToggle()}
		<button
			type="button"
			data-drag-handle
			aria-label={m.composer_drag_reorder()}
			title={m.composer_drag_reorder()}
			class="shrink-0 cursor-grab touch-none rounded p-1 text-surface-800-200 hover:bg-primary-200 active:cursor-grabbing dark:hover:bg-primary-900"
			onkeydown={onHandleKeydown}
		>
			<GripVerticalIcon class="size-4" aria-hidden="true" />
		</button>
	{/snippet}
	{#snippet metadata()}
		{#if view.fileData}
			<AssignmentLink
				href={view.fileData.assignmentHtmlUrl}
				name={view.fileData.assignmentName}
				points={view.fileData.points}
				maxPoints={view.fileData.maxPoints}
				showPoints={false}
			/>
			<SubmissionTags tags={view.fileData.submissionTags} compact />
		{/if}
		<div class="ml-auto shrink-0">
			<VersionSwitch
				{review}
				{view}
				onSwitch={(exerciseId, submissionId) =>
					void review.switchVersion(view.block.id, { exerciseId, submissionId })}
				onAddAsBlock={onAddVersion}
			/>
		</div>
	{/snippet}
	{#snippet actions()}
		{#if view.fileData}
			<PointBadge points={view.fileData.points} maxPoints={view.fileData.maxPoints} />
		{/if}
		{#if commentCount > 0}
			<CommentBadge count={commentCount} />
		{/if}
		<AppMenu
			triggerTitle={m.composer_block_menu()}
			triggerClass="shrink-0 rounded p-1 text-surface-800-200 hover:bg-primary-200 dark:hover:bg-primary-900"
			positioning={{ placement: 'bottom-end' }}
			contentClass="w-52"
		>
			{#snippet trigger()}
				<EllipsisVerticalIcon class="size-4" aria-hidden="true" />
			{/snippet}
			{#if canMoveUp}
				<AppMenuItem onclick={onMoveUp} class="flex items-start gap-2">
					<ArrowUpIcon class="mt-0.5 size-4 shrink-0" aria-hidden="true" />
					{m.review_move_block_up()}
				</AppMenuItem>
			{/if}
			{#if canMoveDown}
				<AppMenuItem onclick={onMoveDown} class="flex items-start gap-2">
					<ArrowDownIcon class="mt-0.5 size-4 shrink-0" aria-hidden="true" />
					{m.review_move_block_down()}
				</AppMenuItem>
			{/if}
			{#if canMoveUp || canMoveDown}
				<hr class="my-1 border-surface-300-700" />
			{/if}
			<AppMenuItem onclick={() => (feedbackOpen = true)} class="flex items-start gap-2">
				<MessageSquareTextIcon class="mt-0.5 size-4 shrink-0" aria-hidden="true" />
				{m.file_show_feedback()}
			</AppMenuItem>
			<AppMenuItem onclick={onRevealInTree} class="flex items-start gap-2">
				<FolderTreeIcon class="mt-0.5 size-4 shrink-0" aria-hidden="true" />
				{m.file_show_in_tree()}
			</AppMenuItem>
			{#if view.fileData?.assignmentHtmlUrl}
				<AppMenuItem
					href={view.fileData.assignmentHtmlUrl}
					target="_blank"
					rel="noopener noreferrer"
					class="flex items-start gap-2"
				>
					<ExternalLinkIcon class="mt-0.5 size-4 shrink-0" aria-hidden="true" />
					{m.file_open_in_aplus()}
				</AppMenuItem>
			{/if}
			<AppMenuItem onclick={() => void copyFileLink()} class="flex items-start gap-2">
				<LinkIcon class="mt-0.5 size-4 shrink-0" aria-hidden="true" />
				{m.file_copy_link()}
			</AppMenuItem>
			<hr class="my-1 border-surface-300-700" />
			<AppMenuItem danger onclick={onRemove} class="flex items-start gap-2">
				<Trash2Icon class="mt-0.5 size-4 shrink-0" aria-hidden="true" />
				{m.review_remove_block()}
			</AppMenuItem>
		</AppMenu>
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
					onAnnotationCopyLink={review.documentId !== null ? copyAnnotationLink : undefined}
					onExitTop={focusHeader}
					onExitBottom={() => onNavigateDown?.()}
					bind:annotations={
						() => review.annotationsFor(view.key),
						(value) => review.setAnnotationsFor(view.key, value)
					}
					onAnnotationsChange={() => review.annotationsChanged(view.key)}
					onAnnotationContentChange={(id, content) =>
						review.setAnnotationContent(view.key, id, content)}
					onAnnotationStaffOnlyChange={(id, staffOnly) =>
						review.setAnnotationStaffOnly(view.key, id, staffOnly)}
					annotationToneChoices={ANNOTATION_TONES}
					annotationToneMeaning="decorative"
					onAnnotationToneChange={(id, tone) => review.setAnnotationTone(view.key, id, tone)}
					{externalAnnotationIds}
					{highlightedAnnotationId}
					{onAnnotationActivate}
				/>
			</FilePreviewBody>
		{:else if view.state === 'error'}
			<div class="space-y-2 p-4 text-sm text-error-700 dark:text-error-400">
				<p>{m.review_file_load_error()}</p>
				<button
					type="button"
					onclick={() => review.prefetch([view.block.ref])}
					class="rounded-md border border-error-300 px-2 py-1 text-xs hover:bg-error-50 dark:border-error-800 dark:hover:bg-error-950"
				>
					{m.composer_retry()}
				</button>
			</div>
		{:else}
			<div class="p-4 text-sm text-surface-800-200">
				{m.review_no_submission()}
			</div>
		{/if}
	{/snippet}
</FileCardShell>

{#if feedbackOpen && view.fileData}
	<AplusFeedbackDialog
		filename={view.fileData.filename}
		feedback={view.fileData.aplusFeedback}
		href={view.fileData.assignmentHtmlUrl}
		onclose={() => (feedbackOpen = false)}
	/>
{/if}
