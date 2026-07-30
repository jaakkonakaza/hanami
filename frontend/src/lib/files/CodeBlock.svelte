<script lang="ts" module>
	export const EMPTY_ANNOTATION_GC_DELAY_MS = 150;
</script>

<script lang="ts">
	import { getOptionalAnnotationNavigation } from '$lib/annotations/annotation-navigation.svelte';
	import { onMount, tick, untrack } from 'svelte';
	import { cn } from '$lib/utils/tailwind';
	import { handleShortcut, shortcuts } from '$lib/utils/keyboard-shortcuts';
	import {
		annotationId,
		contentHtml,
		isEmptyAnnotation,
		isStaffOnly,
		newAnnotation as makeAnnotation,
		setRegion,
		type SourceRegion
	} from '$lib/annotations/annotations';
	import type { Editor } from '@tiptap/core';
	import { MediaQuery } from 'svelte/reactivity';
	import {
		EMPTY_USER_PREFERENCES,
		isPointerSelectionCommentCreationEnabled,
		shouldCollapseTemplateBlocks
	} from '$lib/settings/preferences';
	import { getUserPreferencesState } from '$lib/settings/user-preferences-state.svelte';
	import CodeBlockAnnotationLayer from './CodeBlockAnnotationLayer.svelte';
	import CodeBlockSource from './CodeBlockSource.svelte';
	import CodeSelectionActions from './CodeSelectionActions.svelte';
	import {
		annotationRenderData,
		inlineCommentLayout as createInlineCommentLayout
	} from './codeblock-annotation-geometry';
	import { editorHeightsChanged, lineRectsChanged } from './codeblock-layout';
	import {
		codeLines,
		syntaxPaletteCss,
		templateRanges as findTemplateRanges
	} from './codeblock-model';
	import { codeSelection } from './codeblock-selection';
	import { serverCodeLayout } from './codeblock-ssr-layout';
	import { CodeAnnotationEditorRegistry } from './code-annotation-editor-registry';
	import { CodeBlockMeasurement } from './code-block-measurement';
	import { CodeBlockFocus } from './code-block-focus';
	import { CodeBlockKeyboardNavigation } from './code-block-keyboard';
	import { CodeAnnotationGc } from './code-annotation-gc';
	import { CodeBlockSelectionEvents } from './code-block-selection-events';
	import type { CodeBlockProps } from './code-block-contract';
	import { getOptionalToastState } from '$lib/stores/toast.svelte';
	import { m } from '$lib/paraglide/messages';

	let {
		lines,
		annotations = $bindable(),
		fileKey = '',
		annotatable = true,
		annotationDefaults,
		annotationExtra,
		onSelectionChange,
		onSelectPhrase,
		onExitTop,
		onExitBottom,
		onAnnotationContentChange,
		onAnnotationsChange,
		onAnnotationStaffOnlyChange,
		annotationToneChoices,
		annotationToneMeaning,
		allowAnnotationStaffOnly = true,
		onAnnotationToneChange,
		onAnnotationCopyLink,
		externalAnnotationIds = new Set<string>(),
		highlightedAnnotationId = null,
		onAnnotationActivate,
		pointerSelectionComments,
		collapseTemplateBlocks: collapseTemplateBlocksOverride,
		renderBatchSize,
		onRenderComplete,
		emptyAnnotationGcScheduler = (task) => {
			const timer = setTimeout(task, EMPTY_ANNOTATION_GC_DELAY_MS);
			return () => clearTimeout(timer);
		}
	}: CodeBlockProps = $props();
	const userPreferences = getUserPreferencesState();
	const toast = getOptionalToastState();
	const createCommentsFromPointerSelection = $derived(
		pointerSelectionComments ??
			isPointerSelectionCommentCreationEnabled(
				userPreferences?.preferences ?? EMPTY_USER_PREFERENCES
			)
	);
	const collapseTemplateBlocksByDefault = $derived(
		collapseTemplateBlocksOverride ??
			shouldCollapseTemplateBlocks(userPreferences?.preferences ?? EMPTY_USER_PREFERENCES)
	);
	const isAnnotationExternal = (id: string) => externalAnnotationIds.has(id);

	// Touch selection is tracked through document.selectionchange because
	// contenteditable selection events are unreliable on coarse pointers.
	const coarsePointer = new MediaQuery('(pointer: coarse)', true);
	let editable = $derived(annotatable && !coarsePointer.current);

	const editors = new CodeAnnotationEditorRegistry();

	const registerEditor = (id: string, editor: () => Editor | null) => {
		editors.register(id, editor);
	};

	const unregisterEditor = (id: string) => {
		editors.unregister(id);
	};

	const getEditor = (id: string): Editor | null => {
		return editors.get(id);
	};

	let selectedCode = $state<SourceRegion | null>(null);
	let movingAnnotationId = $state<string | null>(null);
	let selectionActionsVisible = $state(false);

	$effect(() => {
		onSelectionChange?.(
			selectedCode === null || movingAnnotationId !== null
				? null
				: {
						startLine: selectedCode.startLine,
						startColumn: selectedCode.startColumn,
						endLine: selectedCode.endLine,
						endColumn: selectedCode.endColumn
					}
		);
	});

	export function clearSelection() {
		selectedCode = null;
		selectionActionsVisible = movingAnnotationId !== null;
		clearNativeSelection();
	}

	export function appendToAnnotation(id: string, html: string): boolean {
		if (!annotations.some((a) => annotationId(a) === id)) return false;
		return editors.append(id, html);
	}

	export function focusAnnotation(id: string): void {
		if (annotations.some((a) => annotationId(a) === id)) {
			if (isAnnotationExternal(id)) onAnnotationActivate?.(id);
			else void activateAnnotationEditor(id);
		}
	}

	let CommentEditor = $state<typeof import('$lib/annotations/Comment.svelte').default | null>(null);
	let commentEditorLoad: Promise<typeof import('$lib/annotations/Comment.svelte').default> | null =
		null;
	let mounted = false;

	async function loadCommentEditor(): Promise<void> {
		if (CommentEditor) return;
		commentEditorLoad ??= import('$lib/annotations/Comment.svelte').then(
			(module) => module.default
		);
		try {
			const component = await commentEditorLoad;
			if (mounted) CommentEditor = component;
		} catch {
			commentEditorLoad = null;
			if (mounted) {
				toast?.error(m.comment_editor_load_failed_title(), m.comment_editor_load_failed_body());
			}
		}
	}

	onMount(() => {
		mounted = true;
		if (annotatable && annotations.length > 0) void loadCommentEditor();
		return () => {
			mounted = false;
		};
	});

	async function activateAnnotationEditor(id: string, position?: 'start' | 'end'): Promise<void> {
		await loadCommentEditor();
		if (!mounted) return;
		await tick();
		focusController.focus(id, 40, position);
	}

	let lineData = $derived(codeLines(lines));
	const paletteClass = $derived(`code-palette-${lines.paletteId}`);
	const paletteCss = $derived(syntaxPaletteCss(paletteClass, lines.palette));
	let templateRanges = $derived(findTemplateRanges(lineData));

	let renderedAnnotations = $derived(
		movingAnnotationId === null
			? annotations
			: annotations.filter((annotation) => annotationId(annotation) !== movingAnnotationId)
	);
	let annotationsData = $derived(annotationRenderData(renderedAnnotations, lines, lineData));
	let inlineAnnotationsData = $derived(
		annotationsData.filter((annotation) => !isAnnotationExternal(annotation.id))
	);
	let templateRangeOverrides = $state<Record<string, boolean>>({});
	let templateRangeViews = $derived(
		templateRanges.map((range) => {
			const key = `${fileKey}:${range.startIdx}:${range.endIdx}`;
			const startLine = lineData[range.startIdx]?.line ?? range.startIdx + 1;
			const endLine = lineData[range.endIdx]?.line ?? range.endIdx + 1;
			const visibleLineCount = range.firstContentIdx === range.lastContentIdx ? 1 : 2;
			const hiddenLineCount = range.endIdx - range.startIdx + 1 - visibleLineCount;
			const containsAnnotation = annotationsData.some(
				(annotation) => annotation.startLine <= endLine && annotation.endLine >= startLine
			);
			const collapsible =
				range.endIdx - range.startIdx >= 2 && hiddenLineCount > 0 && !containsAnnotation;
			return {
				...range,
				key,
				collapsible,
				collapsed: collapsible && (templateRangeOverrides[key] ?? collapseTemplateBlocksByDefault),
				hiddenLineCount
			};
		})
	);
	async function toggleTemplateRange(key: string) {
		const range = templateRangeViews.find((candidate) => candidate.key === key);
		if (!range?.collapsible) return;
		const activeControl =
			codeEl?.ownerDocument.activeElement?.getAttribute('data-template-control') ?? null;
		const nextControl =
			range.collapsed && activeControl === 'gap'
				? 'label'
				: !range.collapsed && activeControl === 'label'
					? 'gap'
					: null;
		templateRangeOverrides = { ...templateRangeOverrides, [key]: !range.collapsed };
		if (nextControl) {
			await tick();
			containerEl
				.querySelector<HTMLButtonElement>(
					`button[data-template-control="${nextControl}"][data-template-key="${CSS.escape(key)}"]`
				)
				?.focus({ preventScroll: true });
		}
	}

	async function focusCreatedAnnotation(id: string): Promise<void> {
		await tick();
		if (!annotations.some((annotation) => annotationId(annotation) === id)) return;
		if (isAnnotationExternal(id)) onAnnotationActivate?.(id);
		else await activateAnnotationEditor(id);
	}

	function createAnnotation() {
		if (!selectedCode || movingAnnotationId) return;
		const annotation = makeAnnotation(
			{
				startLine: selectedCode.startLine,
				startColumn: selectedCode.startColumn,
				endLine: selectedCode.endLine,
				endColumn: selectedCode.endColumn
			},
			annotationDefaults?.() ?? {}
		);
		annotations.push(annotation);
		onAnnotationsChange?.();
		selectedCode = null;
		selectionActionsVisible = false;
		clearNativeSelection();
		const id = annotationId(annotation);
		void focusCreatedAnnotation(id);
	}

	function clearNativeSelection() {
		codeEl?.ownerDocument.defaultView?.getSelection()?.removeAllRanges();
	}

	function startMovingAnnotation(id: string) {
		annotationGc.suppress(id);
		movingAnnotationId = id;
		if (selectedAnnotation === id) selectedAnnotation = null;
		if (hoveredAnnotation === id) hoveredAnnotation = null;
		selectedCode = null;
		selectionActionsVisible = true;
		clearNativeSelection();
		void tick().then(() => wrapperEl?.focus({ preventScroll: true }));
	}

	function cancelSelectionAction() {
		const id = movingAnnotationId;
		movingAnnotationId = null;
		selectedCode = null;
		selectionActionsVisible = false;
		clearNativeSelection();
		if (id) {
			const annotation = annotations.find((candidate) => annotationId(candidate) === id);
			if (annotation && !isEmptyAnnotation(annotation)) annotationGc.release(id);
			selectedAnnotation = id;
			void tick().then(() => {
				measurement.measure();
				void activateAnnotationEditor(id);
			});
		}
	}

	function confirmMove() {
		if (!movingAnnotationId || !selectedCode) return;
		const id = movingAnnotationId;
		const region = {
			startLine: selectedCode.startLine,
			startColumn: selectedCode.startColumn,
			endLine: selectedCode.endLine,
			endColumn: selectedCode.endColumn
		};
		const annotation = annotations.find((candidate) => annotationId(candidate) === id);
		if (!annotation) return cancelSelectionAction();
		setRegion(annotation, region);
		onAnnotationsChange?.();
		cancelSelectionAction();
	}

	let hoveredAnnotation: string | null = $state(null);
	let selectedAnnotation: string | null = $state(null);

	let containerEl = $state<HTMLElement>()!;
	let wrapperEl = $state<HTMLElement>()!;
	let widthSensorEl = $state<HTMLElement>()!;
	let codeEl = $state<HTMLElement>()!;
	const initialLayout = untrack(() =>
		serverCodeLayout(
			lineData.length,
			inlineAnnotationsData.map((annotation) => ({
				id: annotation.id,
				endLine: annotation.endLine,
				html: contentHtml(annotation.original),
				staffOnly: isStaffOnly(annotation.original)
			})),
			templateRangeViews
		)
	);
	let lineRects: Array<{ top: number; bottom: number; height: number } | undefined> = $state(
		initialLayout.lineRects
	);
	let editorHeights: Record<string, number> = $state(initialLayout.editorHeights);
	const measurement = new CodeBlockMeasurement((next) => {
		if (lineRectsChanged(lineRects, next.lineRects)) lineRects = next.lineRects;
		if (editorHeightsChanged(editorHeights, next.editorHeights)) {
			editorHeights = next.editorHeights;
		}
	});
	const registerLineEl = measurement.registerLine;
	const editorResizeObserver = measurement.observeEditor;
	const onSourceRenderProgress = (renderedLineCount: number, totalLineCount: number) => {
		if (renderedLineCount !== totalLineCount) return;
		measurement.measure();
		onRenderComplete?.();
	};
	const keyboardNavigation = new CodeBlockKeyboardNavigation({
		codeElement: () => codeEl,
		containerElement: () => containerEl,
		wrapperElement: () => wrapperEl,
		annotations: () => annotationsData,
		isAnnotationExternal,
		editor: getEditor,
		activateEditor: (id, position) => void activateAnnotationEditor(id, position),
		onExitTop: () => onExitTop,
		onExitBottom: () => onExitBottom
	});
	const annotationGc = new CodeAnnotationGc({
		schedule: (task) => emptyAnnotationGcScheduler(task),
		container: () => containerEl,
		annotations: () => annotations,
		annotatable: () => annotatable,
		movingAnnotationId: () => movingAnnotationId,
		selectedAnnotationId: () => selectedAnnotation,
		setSelectedAnnotationId: (id) => (selectedAnnotation = id),
		editor: getEditor,
		deleteAnnotation: (id) => deleteComment(id)
	});
	const focusController = new CodeBlockFocus(
		(id) => annotations.some((annotation) => annotationId(annotation) === id),
		getEditor,
		(id) => annotationGc.releaseSuppression(id)
	);
	const selectionEvents = new CodeBlockSelectionEvents({
		codeElement: () => codeEl,
		annotatable: () => annotatable,
		editable: () => editable,
		coarsePointer: () => coarsePointer.current,
		moving: () => movingAnnotationId !== null,
		createFromPointer: () => createCommentsFromPointerSelection,
		selection: () => selectedCode,
		readSelection: readSelectedCode,
		clearSelection: () => (selectedCode = null),
		setActionsVisible: (visible) => (selectionActionsVisible = visible),
		createAnnotation,
		deleteEmptyAnnotations,
		scheduleAfterSelection: (task) => void tick().then(task)
	});

	let inlineCommentLayout = $derived(
		createInlineCommentLayout(inlineAnnotationsData, editorHeights)
	);

	const setSelectedAnnotation = (id: string) => {
		selectedAnnotation = id;
		if (isAnnotationExternal(id)) onAnnotationActivate?.(id);
		else keyboardNavigation.focusAnnotation(id, 'end');
		tick().then(measurement.measure);
	};

	/** An open editor marks its annotation active, so the highlight shows which code it is about. */
	const annotationNavigation = getOptionalAnnotationNavigation();

	const onEditorsFocusIn = (event: FocusEvent) => {
		const target = event.target as HTMLElement | null;
		const editorWrapper = target?.closest<HTMLElement>('.editor-wrapper');
		if (!editorWrapper) return;
		selectedAnnotation = editorWrapper.dataset.annotationId ?? null;
		if (selectedAnnotation && annotationNavigation) {
			annotationNavigation.selectedId = selectedAnnotation;
		}
	};

	// Observing the wrapper would create a feedback loop when spacer measurements resize it.
	onMount(() => {
		const stopMeasuring = measurement.observeWidth(widthSensorEl);
		return () => {
			stopMeasuring();
			selectionEvents.dispose();
			annotationGc.dispose();
			focusController.dispose();
		};
	});

	$effect(() => {
		void lineData;
		void templateRangeViews;
		void annotations.length;
		void inlineCommentLayout.heightsByLine;
		untrack(() => {
			void tick().then(() => measurement.measure());
		});
	});

	$effect(() => {
		void annotatable;
		void codeEl;
		void coarsePointer.current;
		return selectionEvents.observeSelection();
	});

	function deleteComment(id: string) {
		annotationGc.clear(id);
		annotations = annotations.filter((a) => annotationId(a) !== id);
		onAnnotationsChange?.();
		unregisterEditor(id);
	}

	export function focusCode(edge: 'first' | 'last') {
		keyboardNavigation.focusCode(edge);
	}

	function readSelectedCode() {
		selectedCode = codeSelection(
			codeEl,
			lineData.map((line) => line.length)
		);
		selectionActionsVisible = selectedCode !== null || movingAnnotationId !== null;
	}

	function deleteEmptyAnnotations() {
		for (const annotation of annotations) {
			const id = annotationId(annotation);
			const editor = getEditor(id);
			if (editor?.isEmpty) deleteComment(id);
		}
	}

	const onCodeKeydown = (event: KeyboardEvent) => {
		if ((event.target as Element).closest('button')) {
			keyboardNavigation.handleTemplateControlArrow(event, editable);
			return;
		}
		keyboardNavigation.handleCodeArrow(event, editable);
		if (event.defaultPrevented) return;
		if (event.key === 'Escape' && (selectedCode || movingAnnotationId)) {
			event.preventDefault();
			cancelSelectionAction();
			return;
		}
		if (!selectedCode) return;
		if (
			!movingAnnotationId &&
			onSelectPhrase &&
			handleShortcut(event, shortcuts.selectPhrase, onSelectPhrase)
		)
			return;
		if (
			event.key !== 'Enter' ||
			event.metaKey ||
			event.ctrlKey ||
			event.altKey ||
			event.shiftKey ||
			event.repeat ||
			event.isComposing
		)
			return;
		event.preventDefault();
		if (movingAnnotationId) confirmMove();
		else createAnnotation();
	};
</script>

<div
	class={cn('codeblock-root relative isolate', paletteClass)}
	{@attach (node) => {
		containerEl = node;
		measurement.setContainer(node);
	}}
>
	<CodeBlockSource
		{paletteCss}
		lines={lineData}
		templateRanges={templateRangeViews}
		{lineRects}
		annotations={annotationsData}
		spacerHeights={inlineCommentLayout.heightsByLine}
		{editable}
		hoveredAnnotationId={hoveredAnnotation}
		selectedAnnotationId={selectedAnnotation}
		{highlightedAnnotationId}
		bind:wrapperElement={wrapperEl}
		bind:widthSensorElement={widthSensorEl}
		bind:codeElement={codeEl}
		registerLine={registerLineEl}
		onKeydown={onCodeKeydown}
		onMousedown={() => selectionEvents.beginPointerSelection()}
		onKeyup={(event) => selectionEvents.handleKeyup(event)}
		onActivateAnnotation={setSelectedAnnotation}
		onHoverAnnotation={(id) => (hoveredAnnotation = id)}
		onToggleTemplateRange={toggleTemplateRange}
		{renderBatchSize}
		onRenderProgress={onSourceRenderProgress}
	/>

	<CodeBlockAnnotationLayer
		annotations={inlineAnnotationsData}
		{lineRects}
		layout={inlineCommentLayout}
		{annotatable}
		commentEditor={CommentEditor}
		{annotationExtra}
		toneChoices={annotationToneChoices}
		toneMeaning={annotationToneMeaning}
		allowStaffOnly={allowAnnotationStaffOnly}
		observeSize={editorResizeObserver}
		onFocusIn={onEditorsFocusIn}
		onFocusOut={(event) => annotationGc.handleFocusOut(event)}
		onKeydown={(event) => keyboardNavigation.handleEditorArrow(event)}
		onHover={(id) => (hoveredAnnotation = id)}
		onRegisterEditor={(id, editor) => {
			if (editor) registerEditor(id, editor);
			else unregisterEditor(id);
		}}
		onDelete={deleteComment}
		onContentChange={(id, content) => {
			annotationGc.release(id);
			onAnnotationContentChange?.(id, content);
		}}
		onStaffOnlyChange={(id, staffOnly) => onAnnotationStaffOnlyChange?.(id, staffOnly)}
		onToneChange={onAnnotationToneChange}
		onCopyLink={onAnnotationCopyLink}
		onMove={startMovingAnnotation}
		onActionsOpenChange={(id, open) => {
			annotationGc.setMenuOpen(id, open);
		}}
		onActivate={(id) => void activateAnnotationEditor(id)}
	/>
</div>

{#if selectionActionsVisible && (selectedCode || movingAnnotationId)}
	<CodeSelectionActions
		moving={movingAnnotationId !== null}
		hasSelection={selectedCode !== null}
		onCreate={createAnnotation}
		onConfirmMove={confirmMove}
		onCancel={cancelSelectionAction}
		{onSelectPhrase}
	/>
{/if}
