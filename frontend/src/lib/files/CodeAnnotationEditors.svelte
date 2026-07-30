<script lang="ts">
	import type { Editor } from '@tiptap/core';
	import type { Snippet } from 'svelte';
	import {
		contentHtml,
		isEmptyAnnotation,
		tone,
		type Annotation
	} from '$lib/annotations/annotations';
	import type { AnnotationTone } from '$lib/annotations/models';
	import { toneStyles } from '$lib/annotations/tone';
	import { m } from '$lib/paraglide/messages';
	import { cn } from '$lib/utils/tailwind';
	import type { AnnotationRenderData, InlineCommentLayout } from './codeblock-annotation-geometry';
	import type { CodeLineRect } from './codeblock-layout';
	import SanitizedHtml from '$lib/html/SanitizedHtml.svelte';

	type CommentEditorComponent = typeof import('$lib/annotations/Comment.svelte').default;
	type Props = {
		annotations: AnnotationRenderData[];
		lineRects: Array<CodeLineRect | undefined>;
		layout: InlineCommentLayout;
		annotatable: boolean;
		commentEditor: CommentEditorComponent | null;
		annotationExtra?: Snippet<[Annotation]>;
		toneChoices?: readonly AnnotationTone[];
		toneMeaning?: 'grading' | 'decorative';
		allowStaffOnly?: boolean;
		observeSize: (node: HTMLElement) => { destroy: () => void };
		onHover: (id: string | null) => void;
		onRegisterEditor: (id: string, editor: (() => Editor | null) | null) => void;
		onDelete: (id: string) => void;
		onContentChange: (id: string, content: string) => void;
		onStaffOnlyChange: (id: string, staffOnly: boolean) => void;
		onToneChange?: (id: string, value: AnnotationTone) => void;
		onCopyLink?: (annotation: Annotation) => void | Promise<void>;
		onMove: (id: string) => void;
		onActionsOpenChange: (id: string, open: boolean) => void;
		onActivate: (id: string) => void;
	};

	let {
		annotations,
		lineRects,
		layout,
		annotatable,
		commentEditor,
		annotationExtra,
		toneChoices,
		toneMeaning,
		allowStaffOnly = true,
		observeSize,
		onHover,
		onRegisterEditor,
		onDelete,
		onContentChange,
		onStaffOnlyChange,
		onToneChange,
		onCopyLink,
		onMove,
		onActionsOpenChange,
		onActivate
	}: Props = $props();
</script>

{#each annotations as annotation (annotation.id)}
	{@const original = annotation.original}
	{@const lineRect = lineRects[annotation.endLine - 1]}
	{#if lineRect}
		<div
			class="editor-wrapper pointer-events-auto absolute w-full py-2"
			role="presentation"
			data-line={annotation.endLine}
			data-annotation-id={annotation.id}
			use:observeSize
			style={`top:${lineRect.bottom + (layout.offsetsById[annotation.id] ?? 0)}px; left: 0;`}
			onmouseenter={() => onHover(annotation.id)}
			onmouseleave={() => onHover(null)}
		>
			{#if annotatable && commentEditor}
				{@const ActiveComment = commentEditor}
				<ActiveComment
					annotation={original}
					registerEditor={(editor) => onRegisterEditor(annotation.id, editor)}
					deleteComment={() => onDelete(annotation.id)}
					{allowStaffOnly}
					onContentChange={(content) => onContentChange(annotation.id, content)}
					onStaffOnlyChange={(staffOnly) => onStaffOnlyChange(annotation.id, staffOnly)}
					{toneChoices}
					{toneMeaning}
					onToneChange={onToneChange ? (value) => onToneChange(annotation.id, value) : undefined}
					onCopyLink={onCopyLink ? () => onCopyLink(original) : undefined}
					onMove={() => onMove(annotation.id)}
					onActionsOpenChange={(open) => onActionsOpenChange(annotation.id, open)}
					extra={annotationExtra}
				/>
			{:else if !isEmptyAnnotation(original)}
				<div
					data-tone={tone(original)}
					class={cn(
						'relative w-full overflow-hidden rounded border bg-surface-50-950 text-left font-sans whitespace-normal text-surface-950-50 shadow-md shadow-black/10',
						toneStyles[tone(original)].border
					)}
				>
					<button
						type="button"
						onclick={() => onActivate(annotation.id)}
						aria-label={`${m.code_open_annotation()}: ${annotation.startLine}${annotation.endLine === annotation.startLine ? '' : `–${annotation.endLine}`}`}
						class="absolute inset-0 rounded focus-visible:outline-2 focus-visible:outline-focus-ring"
					></button>
					<div
						class="tiptap pointer-events-none relative m-2 prose prose-sm max-w-none dark:prose-invert"
					>
						<SanitizedHtml html={contentHtml(original)} />
					</div>
					<div class="relative">{@render annotationExtra?.(original)}</div>
				</div>
			{/if}
		</div>
	{/if}
{/each}
