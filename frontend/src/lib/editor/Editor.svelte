<script lang="ts">
	import { getContext, onMount, onDestroy, tick, untrack } from 'svelte';
	import { Editor } from '@tiptap/core';
	import BoldIcon from '@lucide/svelte/icons/bold';
	import CodeXmlIcon from '@lucide/svelte/icons/code-xml';
	import EyeOffIcon from '@lucide/svelte/icons/eye-off';
	import Heading1Icon from '@lucide/svelte/icons/heading-1';
	import Heading2Icon from '@lucide/svelte/icons/heading-2';
	import ItalicIcon from '@lucide/svelte/icons/italic';
	import LinkIcon from '@lucide/svelte/icons/link';
	import PilcrowIcon from '@lucide/svelte/icons/pilcrow';
	import SigmaIcon from '@lucide/svelte/icons/sigma';
	import SquareCodeIcon from '@lucide/svelte/icons/square-code';
	import { m } from '$lib/paraglide/messages';
	import AppMenu from '$lib/components/AppMenu.svelte';
	import AppMenuItem from '$lib/components/AppMenuItem.svelte';
	import { REVIEW_HISTORY_CONTEXT, type ReviewHistory } from '$lib/review/history.svelte';
	import {
		COURSE_HIGHLIGHT_LANGUAGES_CONTEXT,
		type CourseHighlightLanguages
	} from '$lib/course/highlight-languages-context';
	import { loadLowlightLanguages } from '$lib/utils/lowlight';
	import { useCommentEditorPreferences } from '$lib/stores/comment-editor-preferences.svelte';
	import { sanitizeEditorHtml } from '$lib/html/sanitized-html';
	import { commentEditorExtensions } from './editor-extensions';
	import { trimTrailingEmptyBlocks } from './editor-document';
	import EditorCodeLanguageOverlays from './EditorCodeLanguageOverlays.svelte';
	import EditorDeleteDialog from './EditorDeleteDialog.svelte';
	import EditorLinkDialog from './EditorLinkDialog.svelte';
	import EditorSurface from './EditorSurface.svelte';
	import EditorToolbar from './EditorToolbar.svelte';
	import { EditorLifecycle } from './editor-lifecycle';
	import { EditorContentState } from './editor-content-state.svelte';
	import {
		codeLanguageControls as measureCodeLanguageControls,
		type CodeLanguageControl
	} from './editor-code-language-layout';
	import { insertInlineMath } from './editor-math';
	import { normalizeEditorLink } from './editor-link';
	import {
		applyEditorAlignment,
		applyEditorFormats,
		editorAlignment,
		editorFormats,
		setEditorCodeLanguage,
		type EditorAlignment
	} from './editor-toolbar';
	import type { CommentEditorProps } from './editor-contract';
	import { commentEditorContentClass } from './editor-content';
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
		externalActionsOpen = false,
		contentClass,
		toneValue,
		toneChoices,
		toneMeaning = 'grading',
		onToneChange
	}: CommentEditorProps = $props();

	const staffOnly = () => annotation.staffOnly ?? false;

	let confirmDeleteOpen = $state(false);
	let linkDialogOpen = $state(false);
	let actionsOpen = $state(false);
	let tonePickerOpen = $state(false);
	let formatMenuOpen = $state(false);
	let formatMenuPosition = $state({ x: 0, y: 0 });
	const toolbarOpen = $derived(
		actionsOpen ||
			tonePickerOpen ||
			formatMenuOpen ||
			linkDialogOpen ||
			confirmDeleteOpen ||
			externalActionsOpen
	);
	let actionsTrigger = $state<HTMLButtonElement | null>(null);
	let linkUrl = $state('');
	let linkError = $state('');
	const contentState = new EditorContentState(
		() => annotation.content,
		(content) => onContentChange(content)
	);

	$effect(() => {
		onActionsOpenChange?.(toolbarOpen);
	});

	function toggleStaffOnly() {
		onStaffOnlyChange?.(!staffOnly());
	}

	const history = getContext<ReviewHistory | undefined>(REVIEW_HISTORY_CONTEXT);
	const courseHighlightLanguages =
		getContext<CourseHighlightLanguages | undefined>(COURSE_HIGHLIGHT_LANGUAGES_CONTEXT) ??
		(() => []);
	const highlightLanguages = $derived(courseHighlightLanguages());
	const commentEditorPreferences = useCommentEditorPreferences();

	let element: HTMLElement | null = $state(null);
	let rootElement: HTMLElement | null = $state(null);
	let editorState: { editor: Editor | null } = $state({ editor: null });
	const lifecycle = new EditorLifecycle();
	let editorMounted = $state(false);
	$effect(() => {
		if (editorMounted) void loadLowlightLanguages(highlightLanguages).catch(() => undefined);
	});
	const initialContent = untrack(() => sanitizeEditorHtml(annotation.content));
	const editorContentClass = commentEditorContentClass(untrack(() => contentClass));
	$effect(() => {
		void editorState.editor;
		registerEditor(() => editorState.editor);
		return () => registerEditor(null);
	});
	$effect(() => {
		if (!history) return;
		const editorId = annotation.id;
		history.editors.set(editorId, () => editorState.editor);
		return () => {
			history.editors.delete(editorId);
		};
	});

	$effect(() => {
		void annotation.content;
		const markdownMode = commentEditorPreferences.markdownMode;
		const editor = editorState.editor;
		untrack(() => contentState.synchronize(editor, markdownMode));
	});

	let selectedAlignment: EditorAlignment = $state('paragraph');
	let toggleGroupItems = $state<string[]>([]);
	let codeLanguageControls: CodeLanguageControl[] = $state([]);

	function syncToolbar(editor: Editor) {
		selectedAlignment = editorAlignment(editor);
		toggleGroupItems = editorFormats(editor);
		updateActiveCodeBlock(editor);
		updateCodeLanguageControls(editor);
	}

	function updateActiveCodeBlock(editor: Editor) {
		clearActiveCodeBlocks();
		if (!editor.isFocused || !editor.isActive('codeBlock')) return;
		const node = editor.view.domAtPos(editor.state.selection.from).node;
		const element = node instanceof HTMLElement ? node : node.parentElement;
		element?.closest('pre')?.setAttribute('data-active-code-block', '');
	}

	function clearActiveCodeBlocks() {
		for (const codeBlock of rootElement?.querySelectorAll('pre[data-active-code-block]') ?? []) {
			codeBlock.removeAttribute('data-active-code-block');
		}
	}

	function updateCodeLanguageControls(editor: Editor) {
		codeLanguageControls = measureCodeLanguageControls(editor, rootElement);
	}

	async function mountEditor(): Promise<void> {
		await loadLowlightLanguages(highlightLanguages).catch(() => undefined);
		if (lifecycle.disposed) return;
		editorMounted = true;
		await tick();
		if (lifecycle.disposed || !element) return;
		editorState.editor = new Editor({
			element: element,
			extensions: commentEditorExtensions({
				disableLocalHistory: history !== undefined,
				mathSourceLabel: m.editor_math_source(),
				placeholder: m.editor_comment_placeholder()
			}),
			editorProps: {
				attributes: {
					class: editorContentClass,
					'aria-label': m.editor_comment_placeholder()
				},
				// Native undo changes the ProseMirror DOM when local history is off. Review history handles undo instead.
				...(history
					? {
							handleDOMEvents: {
								beforeinput: (_view: unknown, event: InputEvent) => {
									if (event.inputType === 'historyUndo') {
										event.preventDefault();
										history.requestUndo?.();
										return true;
									}
									if (event.inputType === 'historyRedo') {
										event.preventDefault();
										history.requestRedo?.();
										return true;
									}
									return false;
								}
							}
						}
					: {})
			},
			content: contentState.initialHtml(initialContent),
			onUpdate: ({ editor }) => {
				contentState.recordEditorUpdate(editor);
			},
			onBlur: ({ editor }) => {
				trimTrailingEmptyBlocks(editor);
				clearActiveCodeBlocks();
				history?.breakCoalescing();
			},
			onFocus: ({ editor }) => syncToolbar(editor),
			onTransaction: ({ editor }) => {
				syncToolbar(editor);
				editorState = { editor };
			}
		});
		lifecycle.observeLayout([rootElement, element], () => {
			if (editorState.editor) updateCodeLanguageControls(editorState.editor);
		});
		if (editorState.editor) syncToolbar(editorState.editor);
	}

	onMount(() => {
		void mountEditor();
	});
	onDestroy(() => {
		editorMounted = false;
		contentState.dispose();
		lifecycle.destroy(editorState.editor);
	});

	function setAlignment(value: EditorAlignment) {
		const editor = editorState.editor;
		if (!editor) return;
		applyEditorAlignment(editor, value);
		restoreEditorFocus(editor);
	}

	function updateFormatting(value: string[]) {
		const editor = editorState.editor;
		if (!editor) return;
		applyEditorFormats(editor, value);
		restoreEditorFocus(editor);
	}

	function toggleFormatting(value: string) {
		updateFormatting(
			toggleGroupItems.includes(value)
				? toggleGroupItems.filter((format) => format !== value)
				: [...toggleGroupItems, value]
		);
	}

	function restoreEditorFocus(editor: Editor) {
		queueMicrotask(() => {
			if (!lifecycle.disposed && editorState.editor === editor) editor.commands.focus();
		});
	}

	function setCodeLanguage(position: number, language: string) {
		if (editorState.editor) setEditorCodeLanguage(editorState.editor, position, language);
	}

	function openLinkDialog() {
		linkUrl = editorState.editor?.getAttributes('link').href ?? '';
		linkError = '';
		linkDialogOpen = true;
	}

	function applyLink() {
		const href = normalizeEditorLink(linkUrl);
		if (!href) {
			linkError = m.editor_link_invalid();
			return;
		}
		editorState.editor?.chain().focus().extendMarkRange('link').setLink({ href }).run();
		linkDialogOpen = false;
	}

	function removeLink() {
		editorState.editor?.chain().focus().extendMarkRange('link').unsetLink().run();
		linkDialogOpen = false;
	}

	function insertMath() {
		const editor = editorState.editor;
		if (editor) insertInlineMath(editor);
	}

	function openFormattingMenu(event: MouseEvent) {
		if (commentEditorPreferences.markdownMode || !editorState.editor) return;
		event.preventDefault();
		formatMenuPosition = { x: event.clientX, y: event.clientY };
		formatMenuOpen = true;
	}
</script>

<div
	class="app group relative"
	data-toolbar-open={toolbarOpen ? '' : undefined}
	data-editor-ready={editorState.editor ? '' : undefined}
	bind:this={rootElement}
>
	{#if staffOnly()}
		<div class="flex min-h-8 items-center gap-2 px-2 pt-1 pr-10">
			<div
				class="flex items-center gap-1.5 text-xs font-medium text-warning-950 dark:text-warning-300"
				role="status"
			>
				<EyeOffIcon class="size-3.5" aria-hidden="true" />
				{m.editor_only_visible_to_staff()}
			</div>
		</div>
	{/if}
	{#if !commentEditorPreferences.markdownMode}
		<EditorCodeLanguageOverlays
			controls={codeLanguageControls}
			languages={highlightLanguages}
			onLanguageChange={setCodeLanguage}
		/>
	{/if}

	<EditorToolbar
		active={editorState.editor !== null || commentEditorPreferences.markdownMode}
		formattingEnabled={!commentEditorPreferences.markdownMode}
		actionsOpen={toolbarOpen}
		bind:menuOpen={actionsOpen}
		bind:menuTrigger={actionsTrigger}
		bind:toneOpen={tonePickerOpen}
		alignment={selectedAlignment}
		formats={toggleGroupItems}
		onAlignmentChange={setAlignment}
		onFormatsChange={updateFormatting}
		onOpenLink={openLinkDialog}
		onInsertMath={insertMath}
		staffOnly={staffOnly()}
		{allowStaffOnly}
		onToggleStaffOnly={toggleStaffOnly}
		{onCopyLink}
		{onMove}
		onDelete={() => (confirmDeleteOpen = true)}
		{toneValue}
		{toneChoices}
		{toneMeaning}
		{onToneChange}
	/>

	<EditorSurface
		id={`annotation-editor-${annotation.id}`}
		bind:element
		editor={editorState.editor}
		markdownMode={commentEditorPreferences.markdownMode}
		markdown={contentState.markdown}
		{initialContent}
		contentClass={editorContentClass}
		mounted={editorMounted}
		onMarkdownChange={(value) => contentState.updateMarkdown(value)}
		onContextMenu={openFormattingMenu}
	/>
</div>

<AppMenu
	bind:open={formatMenuOpen}
	triggerClass="pointer-events-none fixed top-0 left-0 size-0 opacity-0"
	positioning={{
		placement: 'bottom-start',
		getAnchorRect: () => ({
			x: formatMenuPosition.x,
			y: formatMenuPosition.y,
			width: 0,
			height: 0
		})
	}}
	contentClass="w-56"
>
	{#snippet trigger()}<span class="sr-only">{m.editor_toolbar_label()}</span>{/snippet}
	<AppMenuItem onclick={() => setAlignment('heading1')} class="flex items-center gap-2">
		<Heading1Icon class="size-4 shrink-0" aria-hidden="true" />
		{m.editor_heading1()}
	</AppMenuItem>
	<AppMenuItem onclick={() => setAlignment('heading2')} class="flex items-center gap-2">
		<Heading2Icon class="size-4 shrink-0" aria-hidden="true" />
		{m.editor_heading2()}
	</AppMenuItem>
	<AppMenuItem onclick={() => setAlignment('paragraph')} class="flex items-center gap-2">
		<PilcrowIcon class="size-4 shrink-0" aria-hidden="true" />
		{m.editor_paragraph()}
	</AppMenuItem>
	<AppMenuItem onclick={() => setAlignment('code-block')} class="flex items-center gap-2">
		<SquareCodeIcon class="size-4 shrink-0" aria-hidden="true" />
		{m.editor_code_block()}
	</AppMenuItem>
	<hr class="my-1 border-surface-300-700" />
	<AppMenuItem onclick={() => toggleFormatting('bold')} class="flex items-center gap-2">
		<BoldIcon class="size-4 shrink-0" aria-hidden="true" />
		{m.editor_bold()}
	</AppMenuItem>
	<AppMenuItem onclick={() => toggleFormatting('italic')} class="flex items-center gap-2">
		<ItalicIcon class="size-4 shrink-0" aria-hidden="true" />
		{m.editor_italic()}
	</AppMenuItem>
	<AppMenuItem onclick={() => toggleFormatting('code')} class="flex items-center gap-2">
		<CodeXmlIcon class="size-4 shrink-0" aria-hidden="true" />
		{m.editor_inline_code()}
	</AppMenuItem>
	<AppMenuItem onclick={openLinkDialog} class="flex items-center gap-2">
		<LinkIcon class="size-4 shrink-0" aria-hidden="true" />
		{m.editor_add_link()}
	</AppMenuItem>
	<AppMenuItem
		onclick={insertMath}
		disabled={selectedAlignment === 'code-block'}
		class="flex items-center gap-2"
	>
		<SigmaIcon class="size-4 shrink-0" aria-hidden="true" />
		{m.editor_math()}
	</AppMenuItem>
</AppMenu>

{#if confirmDeleteOpen}
	<EditorDeleteDialog
		returnFocus={actionsTrigger}
		onconfirm={() => {
			deleteComment();
			confirmDeleteOpen = false;
		}}
		onclose={() => (confirmDeleteOpen = false)}
	/>
{/if}

{#if linkDialogOpen}
	<EditorLinkDialog
		value={linkUrl}
		active={editorState.editor?.isActive('link') ?? false}
		onvaluechange={(value) => {
			linkUrl = value;
			linkError = '';
		}}
		error={linkError}
		onapply={applyLink}
		onremove={removeLink}
		onclose={() => (linkDialogOpen = false)}
	/>
{/if}

<style>
	@property --comment-editor-padding-block {
		syntax: '<length>';
		inherits: true;
		initial-value: 16px;
	}

	.app {
		--comment-editor-padding-block: 1rem;
		--comment-editor-toolbar-space: 2rem;
		--comment-editor-motion-duration: 150ms;
		--comment-editor-motion-easing: cubic-bezier(0, 0, 0.2, 1);
	}

	.app:focus-within,
	.app[data-toolbar-open] {
		--comment-editor-padding-block: 0.25rem;
	}

	@media (hover: hover) {
		:global([data-annotation-id]:hover) .app {
			--comment-editor-padding-block: 0.25rem;
		}
	}

	.app[data-editor-ready] {
		transition: --comment-editor-padding-block var(--comment-editor-motion-duration)
			var(--comment-editor-motion-easing);
	}

	@media (prefers-reduced-motion: reduce) {
		.app[data-editor-ready] {
			transition: none;
		}
	}
</style>
