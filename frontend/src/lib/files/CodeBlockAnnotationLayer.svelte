<script lang="ts">
	import type { Editor } from '@tiptap/core';
	import type { Snippet } from 'svelte';
	import type { Annotation } from '$lib/annotations/annotations';
	import type { AnnotationTone } from '$lib/annotations/models';
	import CodeAnnotationEditors from './CodeAnnotationEditors.svelte';
	import type { AnnotationRenderData, InlineCommentLayout } from './codeblock-annotation-geometry';
	import type { CodeLineRect } from './codeblock-layout';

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
		onFocusIn: (event: FocusEvent) => void;
		onFocusOut: (event: FocusEvent) => void;
		onKeydown: (event: KeyboardEvent) => void;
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
		onFocusIn,
		onFocusOut,
		onKeydown,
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

<div
	class="codeblock-layer pointer-events-none absolute top-0 right-4 bottom-0 left-14 z-30"
	onfocusin={onFocusIn}
	onfocusout={onFocusOut}
	onkeydowncapture={onKeydown}
>
	<CodeAnnotationEditors
		{annotations}
		{lineRects}
		{layout}
		{annotatable}
		{commentEditor}
		{annotationExtra}
		{toneChoices}
		{toneMeaning}
		{allowStaffOnly}
		{observeSize}
		{onHover}
		{onRegisterEditor}
		{onDelete}
		{onContentChange}
		{onStaffOnlyChange}
		{onToneChange}
		{onCopyLink}
		{onMove}
		{onActionsOpenChange}
		{onActivate}
	/>
</div>
