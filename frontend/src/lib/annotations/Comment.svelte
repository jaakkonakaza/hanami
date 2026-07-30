<script lang="ts">
	import LazyEditor from '$lib/editor/LazyEditor.svelte';
	import type { Editor as TiptapEditor } from '@tiptap/core';
	import type { Snippet } from 'svelte';
	import {
		annotationId,
		contentHtml,
		isStaffOnly,
		tone,
		type Annotation
	} from '$lib/annotations/annotations';
	import type { AnnotationTone } from '$lib/annotations/models';
	import { cn } from '$lib/utils/tailwind';
	import { toneStyles } from '$lib/annotations/tone';

	type Props = {
		annotation: Annotation;
		registerEditor: (getEditor: (() => TiptapEditor | null) | null) => void;
		deleteComment: () => void;
		allowStaffOnly?: boolean;
		onContentChange: (content: string) => void;
		onStaffOnlyChange?: (staffOnly: boolean) => void;
		onCopyLink?: () => void | Promise<void>;
		onMove?: () => void;
		onActionsOpenChange?: (open: boolean) => void;
		toneChoices?: readonly AnnotationTone[];
		toneMeaning?: 'grading' | 'decorative';
		onToneChange?: (tone: AnnotationTone) => void;
		/** Host-provided footer inside the card (e.g. grading's category chip). */
		extra?: Snippet<[Annotation]>;
	};
	const {
		annotation,
		registerEditor,
		deleteComment,
		allowStaffOnly = false,
		onContentChange,
		onStaffOnlyChange,
		onCopyLink,
		onMove,
		onActionsOpenChange,
		toneChoices,
		toneMeaning = 'grading',
		onToneChange,
		extra
	}: Props = $props();
	// Editor edits a structural { id, content, staffOnly } view; the getters
	// read through the accessors so the deep $state proxy keeps the editor's
	// external-change sync reactive (undo rewrites message.markdown).
	const editable = {
		get id() {
			return annotationId(annotation);
		},
		get content() {
			return contentHtml(annotation);
		},
		get staffOnly() {
			return isStaffOnly(annotation);
		}
	};
</script>

{#key editable.id}
	<div
		data-annotation-id={editable.id}
		data-tone={tone(annotation)}
		class={cn(
			'group/comment relative overflow-hidden rounded border border-surface-300-700 bg-surface-50-950 font-sans whitespace-normal text-surface-950-50 shadow-md shadow-black/10',
			onToneChange && toneStyles[tone(annotation)].border
		)}
	>
		<LazyEditor
			annotation={editable}
			{registerEditor}
			{deleteComment}
			{allowStaffOnly}
			{onContentChange}
			{onStaffOnlyChange}
			{onCopyLink}
			{onMove}
			{onActionsOpenChange}
			toneValue={onToneChange ? tone(annotation) : undefined}
			{toneChoices}
			{toneMeaning}
			{onToneChange}
		/>
		{@render extra?.(annotation)}
	</div>
{/key}
