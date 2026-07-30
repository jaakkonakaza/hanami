<script lang="ts">
	import ThreePanelWorkspace from '$lib/workspace/ThreePanelWorkspace.svelte';
	import FileTextIcon from '@lucide/svelte/icons/file-text';
	import FolderTreeIcon from '@lucide/svelte/icons/folder-tree';
	import ToolRailButton from '$lib/workspace/ToolRailButton.svelte';
	import type { DividerJunction } from '$lib/components/divider-junction.svelte';
	import LibraryPane from './LibraryPane.svelte';
	import MobileBar from './MobileBar.svelte';
	import ReviewDocumentPane from './ReviewDocumentPane.svelte';
	import ReviewNavbarController from './ReviewNavbarController.svelte';
	import ReviewWorkspaceDialogs from './ReviewWorkspaceDialogs.svelte';
	import { ReviewState } from '$lib/review/review-state.svelte';
	import { installSelectionGuard } from './selection-guard';
	import {
		annotationId,
		isEmptyAnnotation,
		startColumn,
		startLine,
		type Annotation
	} from '$lib/annotations/annotations';
	import { revealAnnotationComment } from '$lib/review/deep-link';
	import { scrollToElement } from '$lib/utils/scroll';
	import { persistedState } from '$lib/stores/persisted.svelte';
	import { TREE_SETTINGS_DEFAULTS, treeSettingsKey } from './tree-settings';
	import { onDestroy, onMount, setContext, tick, untrack } from 'svelte';
	import { getSubmissionFiles } from '$lib/review/review.remote';
	import { saveStudentDocument } from '$lib/review/save.remote';
	import { REVIEW_HISTORY_CONTEXT } from '$lib/review/history.svelte';
	import { SvelteURL } from 'svelte/reactivity';
	import { beforeNavigate, replaceState } from '$app/navigation';
	import { page } from '$app/state';
	import type { ReviewWorkspaceData, ReviewWorkspaceDocument } from '$lib/review/review-workspace';
	import { getSaveStatusState } from '$lib/stores/save-status.svelte';
	import { m } from '$lib/paraglide/messages';
	import {
		ANNOTATION_WORKSPACE_PREFERENCE_SCOPE,
		EMPTY_USER_PREFERENCES,
		commentPlacement,
		preferenceScope
	} from '$lib/settings/preferences';
	import { saveFilterPreferences } from '$lib/settings/save-preferences';
	import { getUserPreferencesState } from '$lib/settings/user-preferences-state.svelte';
	import { getToastState } from '$lib/stores/toast.svelte';
	import RevisionConflictAlert from '$lib/components/RevisionConflictAlert.svelte';
	import { handleReviewNavigation } from '$lib/review/review-navigation';
	import { ReviewBlockController } from './review-block-controller.svelte';
	import { ReviewWorkspaceViewport } from './review-workspace-viewport.svelte';
	import { getViewport } from '$lib/workspace/viewport.svelte';
	import { ReviewHistoryController } from './review-history-controller';
	import { ReviewDeepLinkController } from './review-deep-link-controller';
	import { handleReviewShortcut } from './review-shortcuts';
	import { ReviewWorkspaceSession } from '$lib/review/review-workspace-session.svelte';
	import RegionLoadError from '$lib/components/RegionLoadError.svelte';
	import { reviewWorkspaceLoadKey } from '$lib/navigation/load-keys';
	import { streamedRegionOutcome, type StreamedRegion } from '$lib/navigation/streamed-region';
	import { useNavbarKeyboardHelp } from '$lib/navbar/navbar.svelte';
	import AnnotationRail, { type AnnotationRailEntry } from '$lib/annotations/AnnotationRail.svelte';
	import {
		AnnotationNavigationController,
		provideAnnotationNavigation
	} from '$lib/annotations/annotation-navigation.svelte';
	import Comment from '$lib/annotations/Comment.svelte';
	import { ANNOTATION_TONES } from '$lib/annotations/tone';
	import { AnnotationRailEditorController } from '$lib/annotations/annotation-editor-focus';
	import { loadDocumentPage } from '$lib/documents/document-pages.remote';
	import { refreshRemoteQuery } from '$lib/query/remote-query';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import BracesIcon from '@lucide/svelte/icons/braces';
	import MessageSquareIcon from '@lucide/svelte/icons/message-square';
	import XIcon from '@lucide/svelte/icons/x';
	import { btnPrimary } from '$lib/utils/tailwind';
	let {
		data,
		document: initialDocument,
		documentId: initialDocumentId,
		updatedAtMillis: initialUpdatedAtMillis = null,
		filesRegion
	}: { data: ReviewWorkspaceData } & ReviewWorkspaceDocument = $props();
	const saveStatus = getSaveStatusState();
	const toast = getToastState();

	const feedbacksBase = $derived(`/${data.course!.slug}/feedbacks`);
	const userPreferences = getUserPreferencesState();
	const viewport = getViewport();
	const commentsInRailPreference = $derived(
		commentPlacement(
			userPreferences?.preferences ?? data.preferences ?? EMPTY_USER_PREFERENCES,
			viewport.medium
		) === 'rail'
	);
	let commentRailOverride = $state<boolean | null>(null);
	let savingCommentRail = $state(false);
	const commentRailOpen = $derived(commentRailOverride ?? commentsInRailPreference);

	function documentCreatedUrl(id: string): string {
		const url = new SvelteURL(page.url.href);
		url.pathname = `${feedbacksBase}/${id}`;
		url.searchParams.delete('student');
		return `${url.pathname}${url.search}${url.hash}`;
	}

	const initialTreePreference = (() => {
		const scope = preferenceScope('review-tree');
		return {
			key: treeSettingsKey(),
			scope,
			persist: data.preferences !== undefined,
			value: (data.preferences ?? EMPTY_USER_PREFERENCES).filters[scope] ?? null
		};
	})();
	const treeSettings = persistedState(initialTreePreference.key, TREE_SETTINGS_DEFAULTS, {
		initial: initialTreePreference.value,
		onChange: (value) => {
			if (!initialTreePreference.persist) return;
			void saveFilterPreferences(initialTreePreference.scope, value).catch(() => {
				toast.error(m.toast_save_failed_title(), m.toast_save_failed_body());
			});
		}
	});

	const review = untrack(
		() =>
			new ReviewState({
				courseId: data.course!.id,
				studentId: data.studentId!,
				lang: data.lang,
				document: initialDocument,
				documentId: initialDocumentId,
				updatedAtMillis: initialUpdatedAtMillis,
				initialFiles: filesRegion?.result?.ok ? filesRegion.result.value : [],
				deferInitialFilePrefetch: filesRegion !== undefined,
				initialTreeView: treeSettings.value.view,
				openSource: 'blocks',
				saveStatus,
				loadFiles: (input) => getSubmissionFiles(input),
				saveDocument: (input) => saveStudentDocument(input),
				onDocumentCreated: (id) => replaceState(documentCreatedUrl(id), page.state)
			})
	);
	$effect(() => {
		if (!filesRegion) return;
		let active = true;
		void streamedRegionOutcome(filesRegion).then(
			(files) => {
				if (active) review.resolveInitialFiles(files.ok ? files.value : []);
			},
			() => {
				if (active) review.resolveInitialFiles([]);
			}
		);
		return () => {
			active = false;
		};
	});
	review.attach();
	onDestroy(() => review.dispose());
	setContext(REVIEW_HISTORY_CONTEXT, review.history);
	const session = untrack(() => new ReviewWorkspaceSession(data, review));
	$effect(() => session.sync(data));

	/**
	 * Any region that could not load, for one shared retry banner rather than one per region. A
	 * rejected region counts as failed: a backend operation timeout aborts with a cancellation-shaped
	 * error, and letting that reject here would tear the workspace down instead of offering a retry.
	 */
	const failed = (region: Promise<StreamedRegion<unknown>>) =>
		region.then(
			(settled) => !settled.ok,
			() => true
		);
	const streamFailure = $derived(
		Promise.all([
			failed(streamedRegionOutcome(data.weeksRegion)),
			failed(streamedRegionOutcome(data.studentWeeksRegion)),
			failed(streamedRegionOutcome(data.studentNameRegion)),
			failed(streamedRegionOutcome(data.documentsRegion))
		]).then((regions) => regions.some(Boolean))
	);

	let conflictReloading = false;
	function reloadConflict() {
		conflictReloading = true;
		window.location.reload();
	}

	beforeNavigate((navigation) => {
		handleReviewNavigation(navigation, {
			conflicted: review.conflicted,
			saveStatus: saveStatus.value,
			reloadingConflict: conflictReloading,
			save: () => review.save()
		});
	});

	$effect(() => review.setTreeView(treeSettings.value.view));
	let sheetOpen = $state(false);
	let libraryOpen = $state(true);
	let emailOpen = $state(false);
	let switcherOpen = $state(false);
	let quickOpenOpen = $state(false);
	let helpOpen = $state(false);
	let sarifOpen = $state(false);
	let sarifSource = $state<string | null>(null);
	let sarifBaseline = $state<string | null>(null);
	let sarifConflicted = $state(false);
	let sarifObservedModelFingerprint = $state<string | null>(null);
	let publicationTarget = $state<boolean | null>(null);
	let documentTitleElement = $state<HTMLInputElement | null>(null);
	const commentsExternal = $derived(viewport.medium && commentRailOpen && !sarifOpen);
	const commentRailActionLabel = $derived(
		commentRailOpen && !sarifOpen ? m.review_comment_rail_hide() : m.review_comment_rail_show()
	);
	const sarifActionLabel = $derived(sarifOpen ? m.document_sarif_close() : m.document_sarif_view());
	useNavbarKeyboardHelp(() => (helpOpen = true));

	function closeSarif(): void {
		sarifOpen = false;
		sarifSource = null;
		sarifBaseline = null;
		sarifConflicted = false;
		sarifObservedModelFingerprint = null;
	}

	async function setCommentRail(open: boolean): Promise<void> {
		if (savingCommentRail) return;
		const previousOverride = commentRailOverride;
		commentRailOverride = open;
		if (!userPreferences) return;
		const previous =
			userPreferences.preferences.filters[ANNOTATION_WORKSPACE_PREFERENCE_SCOPE] ?? {};
		const next = { ...previous, commentRail: open };
		userPreferences.setFilterScope(ANNOTATION_WORKSPACE_PREFERENCE_SCOPE, next);
		commentRailOverride = null;
		savingCommentRail = true;
		try {
			await saveFilterPreferences(ANNOTATION_WORKSPACE_PREFERENCE_SCOPE, next);
		} catch {
			userPreferences.setFilterScope(ANNOTATION_WORKSPACE_PREFERENCE_SCOPE, previous);
			commentRailOverride = previousOverride;
			toast.error(m.toast_save_failed_title(), m.toast_save_failed_body());
		} finally {
			savingCommentRail = false;
		}
	}

	function toggleCommentRail(): void {
		if (sarifOpen) {
			sarifOpen = false;
			void setCommentRail(true);
			return;
		}
		void setCommentRail(!commentRailOpen);
	}

	function toggleSarifPanel(): void {
		if (!sarifOpen) {
			sarifOpen = true;
			return;
		}
		closeSarif();
		void setCommentRail(false);
	}

	function toggleLibraryPane(pane: 'files' | 'outline'): void {
		if (libraryOpen && treeSettings.value.pane === pane) {
			libraryOpen = false;
			return;
		}
		treeSettings.value.pane = pane;
		libraryOpen = true;
	}

	function collapseAside(): void {
		if (sarifOpen) closeSarif();
		else void setCommentRail(false);
	}

	const annotationNavigation = provideAnnotationNavigation(new AnnotationNavigationController());
	const railEditors = new AnnotationRailEditorController((id) =>
		railEntries.some((entry) => entry.id === id)
	);
	type ReviewRailEntry = AnnotationRailEntry & {
		key: string;
		blockId: string;
		annotation: Annotation;
	};
	const railEntries = $derived.by(() => {
		const viewsByBlock = new Map(review.fileBlockViews.map((view) => [view.block.id, view]));
		const includedKeys: Record<string, true> = {};
		const result: ReviewRailEntry[] = [];
		for (const block of review.blocks) {
			if (block.type !== 'file') continue;
			const view = viewsByBlock.get(block.id);
			if (!view || includedKeys[view.key]) continue;
			includedKeys[view.key] = true;
			const annotations = [...(review.doc.fileAnnotations[view.key] ?? [])].sort(
				(a, b) => startLine(a) - startLine(b) || startColumn(a) - startColumn(b)
			);
			for (const annotation of annotations) {
				const id = annotationId(annotation);
				result.push({
					id,
					key: view.key,
					blockId: block.id,
					sourceContext: `${view.fileData?.filename ?? block.ref.filename}:${startLine(annotation)}`,
					annotation,
					focus: (position = 'end') => railEditors.focus(id, position)
				});
			}
		}
		return result;
	});

	function deleteRailComment(key: string, id: string) {
		review.setAnnotationsFor(
			key,
			review.annotationsFor(key).filter((annotation) => annotationId(annotation) !== id)
		);
		railEditors.forget(id);
	}

	function onRailFocusOut(event: FocusEvent, entry: ReviewRailEntry) {
		railEditors.handleFocusOut(
			event,
			entry.id,
			() => {
				const annotation = review
					.annotationsFor(entry.key)
					.find((item) => annotationId(item) === entry.id);
				return annotation ? isEmptyAnnotation(annotation) : false;
			},
			() => deleteRailComment(entry.key, entry.id)
		);
	}

	$effect(() => {
		const cleanups = railEntries.map((entry) =>
			annotationNavigation.registerSourceActivator(entry.id, () =>
				revealOutlineAnnotation(entry.blockId, entry.id)
			)
		);
		return () => cleanups.forEach((cleanup) => cleanup());
	});

	function scrollToBlock(elementId: string) {
		scrollToElement(elementId, { offset: 6 });
	}
	const blockController = new ReviewBlockController(review, scrollToBlock);
	onDestroy(() => blockController.dispose());

	async function copyAnnotationLink(annotation: Annotation) {
		await navigator.clipboard.writeText(
			`${location.origin}${location.pathname}#a-${annotationId(annotation)}`
		);
		toast.success(m.review_link_copied());
	}

	async function focusRailAnnotation(id: string) {
		await annotationNavigation.revealRailEntry(id, { focus: true });
	}

	onDestroy(() => {
		railEditors.dispose();
	});

	const visibleBlocks = new ReviewWorkspaceViewport(() => review.blocks);
	let focusUpdateTimeout: ReturnType<typeof setTimeout> | undefined;
	function scheduleFocusUpdate() {
		clearTimeout(focusUpdateTimeout);
		focusUpdateTimeout = setTimeout(() => visibleBlocks.updateFocus(), 0);
	}
	onDestroy(() => clearTimeout(focusUpdateTimeout));
	const activeBlockId = $derived(visibleBlocks.activeBlockId);
	const activeFileBlockId = $derived(visibleBlocks.activeFileBlockId);
	$effect(() => {
		const ids = review.blocks.map((block) => block.id);
		return visibleBlocks.observe(ids);
	});

	async function revealOutlineAnnotation(blockId: string, id: string) {
		const block = review.blocks.find(
			(candidate) => candidate.id === blockId && candidate.type === 'file'
		);
		if (!block || block.type !== 'file') return;
		blockController.collapsedIds.delete(blockId);
		await review.loadFile(block.ref);
		await tick();
		await revealAnnotationComment(id);
	}

	function onAddFiles() {
		if (viewport.medium) quickOpenOpen = true;
		else sheetOpen = true;
	}

	async function focusFilter() {
		treeSettings.value.pane = 'files';
		if (!viewport.medium) sheetOpen = true;
		await tick();
		document.getElementById('composer-file-filter')?.focus();
	}

	const historyController = new ReviewHistoryController({
		review,
		blocks: blockController,
		scrollToBlock,
		commentsInRail: () => commentsExternal,
		revealRailAnnotation: (id) => void annotationNavigation.revealRailEntry(id)
	});
	onDestroy(() => historyController.dispose());
	const deepLinks = new ReviewDeepLinkController({
		review,
		blocks: blockController,
		scrollToBlock,
		commentsInRail: () => commentsExternal,
		focusRailAnnotation
	});

	onMount(() => {
		const onHashChange = () => void deepLinks.open(location.hash);
		const onPointerDown = (event: PointerEvent) => {
			const target = event.target instanceof Element ? event.target : null;
			if (target?.closest('[data-annotation-id], [data-annotation-rail-entry]')) return;
			annotationNavigation.clearSelection();
		};
		void deepLinks.open(location.hash);
		window.addEventListener('hashchange', onHashChange);
		window.addEventListener('pointerdown', onPointerDown, true);
		return () => {
			window.removeEventListener('hashchange', onHashChange);
			window.removeEventListener('pointerdown', onPointerDown, true);
		};
	});

	const isMac = $derived(data.isMac);

	function onWindowKeydown(event: KeyboardEvent) {
		handleReviewShortcut(event, {
			isMac,
			save: () => void review.save(),
			toggleStudentSwitcher: () => (switcherOpen = !switcherOpen),
			toggleQuickOpen: () => (quickOpenOpen = !quickOpenOpen),
			editSarif: () => (sarifOpen = true),
			undo: () => historyController.undo(),
			redo: () => historyController.redo(),
			showHelp: () => (helpOpen = true),
			focusFilter: () => void focusFilter()
		});
	}

	$effect(() => installSelectionGuard(window.document));
</script>

{#snippet library(_junction: DividerJunction)}
	<LibraryPane
		{review}
		filterState={blockController.filterState}
		settings={treeSettings}
		{activeBlockId}
		{activeFileBlockId}
		treeRevealRequest={blockController.treeRevealRequest}
		onFileActivated={(target) => void blockController.activateFile(target)}
		onVersionActivated={(base, exerciseId, submissionId) =>
			void blockController.activateSubmission(base, exerciseId, submissionId)}
		onRemoveFile={(target) => blockController.requestRemove(blockController.viewsForTarget(target))}
		onRemoveBlocks={(blockIds) =>
			blockController.requestRemove(
				review.fileBlockViews.filter((view) => blockIds.includes(view.block.id))
			)}
		onCloseEmptyBlocks={(blockIds) =>
			blockController.requestRemove(
				review.fileBlockViews.filter(
					(view) => blockIds.includes(view.block.id) && review.annotationCount(view.key) === 0
				)
			)}
		onCloseEmptyFiles={() => blockController.closeEmptyFiles()}
		onActivateTitle={() => documentTitleElement?.focus()}
		onActivateBlock={(blockId) => void blockController.activateBlock(blockId)}
		onActivateAnnotation={(blockId, id) => void revealOutlineAnnotation(blockId, id)}
	/>
{/snippet}

{#snippet libraryTools()}
	{#each [{ value: 'files', label: m.composer_pane_files, icon: FolderTreeIcon }, { value: 'outline', label: m.composer_pane_document, icon: FileTextIcon }] as const as option (option.value)}
		<ToolRailButton
			icon={option.icon}
			label={option.label()}
			pressed={libraryOpen && treeSettings.value.pane === option.value}
			data-library-view={option.value}
			onclick={() => toggleLibraryPane(option.value)}
		/>
	{/each}
{/snippet}

{#snippet documentPane()}
	<ReviewDocumentPane
		{review}
		bind:titleElement={documentTitleElement}
		collapsedIds={blockController.collapsedIds}
		highlightKey={blockController.highlightKey}
		focusCommentId={blockController.focusCommentId}
		{commentsExternal}
		highlightedAnnotationId={annotationNavigation.selectedId}
		onAnnotationActivate={(id) => void focusRailAnnotation(id)}
		onAddComment={(index) => void blockController.addComment(index)}
		{onAddFiles}
		onRemoveFile={(view) => blockController.requestRemove([view])}
		onRevealFile={(blockId) => {
			treeSettings.value.pane = 'files';
			blockController.revealFileInTree(blockId);
		}}
		onAddVersion={(view, exerciseId, submissionId) =>
			void blockController.addVersionBlock(view, exerciseId, submissionId)}
	/>
{/snippet}

{#snippet documentTools()}
	<ToolRailButton
		icon={MessageSquareIcon}
		label={commentRailActionLabel}
		pressed={commentRailOpen && !sarifOpen}
		data-review-comment-rail
		onclick={toggleCommentRail}
	/>
	<ToolRailButton
		icon={BracesIcon}
		label={sarifActionLabel}
		pressed={sarifOpen}
		data-review-sarif
		onclick={toggleSarifPanel}
	/>
{/snippet}

{#snippet railComment(entry: ReviewRailEntry)}
	<div onfocusout={(event) => onRailFocusOut(event, entry)}>
		<Comment
			annotation={entry.annotation}
			registerEditor={(getEditor) => railEditors.register(entry.id, getEditor)}
			deleteComment={() => deleteRailComment(entry.key, entry.id)}
			allowStaffOnly
			onContentChange={(content) => review.setAnnotationContent(entry.key, entry.id, content)}
			onStaffOnlyChange={(staffOnly) =>
				review.setAnnotationStaffOnly(entry.key, entry.id, staffOnly)}
			toneChoices={ANNOTATION_TONES}
			toneMeaning="decorative"
			onToneChange={(tone) => review.setAnnotationTone(entry.key, entry.id, tone)}
			onCopyLink={() => copyAnnotationLink(entry.annotation)}
		/>
	</div>
{/snippet}

{#snippet commentRailPane()}
	<AnnotationRail
		label={m.students_table_comments()}
		entries={railEntries}
		content={railComment}
		empty={m.review_comment_rail_empty()}
		showLabel={false}
		compact
	/>
{/snippet}

{#snippet sarifPanel()}
	<svelte:boundary>
		{#snippet pending()}
			<section
				class="flex h-full min-h-0 flex-col bg-surface-50-950"
				aria-label={m.document_sarif_title()}
			>
				<header
					class="flex min-h-14 shrink-0 items-center gap-3 border-b border-surface-200-800 px-4"
				>
					<h2 class="truncate font-semibold text-surface-950-50">
						{m.document_sarif_title()}
					</h2>
					{#if !viewport.medium}
						<button
							type="button"
							class="touch-target ml-auto btn-icon preset-tonal btn-icon-sm"
							aria-label={m.dialog_close()}
							title={m.dialog_close()}
							onclick={closeSarif}
						>
							<XIcon class="size-4" aria-hidden="true" />
						</button>
					{/if}
				</header>
				<div class="flex min-h-0 flex-1 items-center justify-center p-5">
					<div class="flex items-center gap-2 text-sm text-surface-600-400">
						<LoaderIcon class="size-4 animate-spin" aria-hidden="true" />
						{m.document_sarif_loading()}
					</div>
				</div>
			</section>
		{/snippet}

		{#snippet failed(_error, reset)}
			<section
				class="flex h-full min-h-0 flex-col bg-surface-50-950"
				aria-label={m.document_sarif_load_failed_title()}
			>
				<header
					class="flex min-h-14 shrink-0 items-center gap-3 border-b border-surface-200-800 px-4"
				>
					<h2 class="truncate font-semibold text-surface-950-50">
						{m.document_sarif_load_failed_title()}
					</h2>
					{#if !viewport.medium}
						<button
							type="button"
							class="touch-target ml-auto btn-icon preset-tonal btn-icon-sm"
							aria-label={m.dialog_close()}
							title={m.dialog_close()}
							onclick={closeSarif}
						>
							<XIcon class="size-4" aria-hidden="true" />
						</button>
					{/if}
				</header>
				<div class="flex min-h-0 flex-1 flex-col items-start justify-center gap-4 p-5">
					<p role="alert" class="text-sm text-surface-700-300">
						{m.document_sarif_load_failed_body()}
					</p>
					<button type="button" class={btnPrimary} onclick={reset}>{m.common_retry()}</button>
				</div>
			</section>
		{/snippet}

		{#await import('./SarifEditorPanel.svelte') then { default: SarifEditorPanel }}
			<SarifEditorPanel
				{review}
				bind:source={sarifSource}
				bind:baseline={sarifBaseline}
				bind:conflicted={sarifConflicted}
				bind:observedModelFingerprint={sarifObservedModelFingerprint}
				onclose={closeSarif}
				showClose={!viewport.medium}
			/>
		{/await}
	</svelte:boundary>
{/snippet}

{#snippet bar()}
	<MobileBar
		{review}
		hidden={visibleBlocks.editorFocused}
		onFiles={() => (sheetOpen = true)}
		onAddComment={() => void blockController.addComment(review.blocks.length)}
		onEmail={() => (emailOpen = true)}
		onUndo={() => historyController.undo()}
		onRedo={() => historyController.redo()}
	/>
{/snippet}

<svelte:window
	onkeydown={onWindowKeydown}
	onfocusin={() => visibleBlocks.updateFocus()}
	onfocusout={scheduleFocusUpdate}
/>

<ReviewNavbarController
	{review}
	studentName={session.studentName}
	studentId={data.studentId}
	documents={session.documents}
	hasMoreDocuments={session.documentNextCursor !== null}
	documentsLoading={session.documentsLoading}
	documentsLoadError={session.documentsLoadError}
	onloadMoreDocuments={() =>
		void session.loadMoreDocuments((input) => refreshRemoteQuery(loadDocumentPage(input)))}
	{feedbacksBase}
	onSwitchStudent={() => (switcherOpen = true)}
	onEmail={() => (emailOpen = true)}
	onChangePublication={(published) => (publicationTarget = published)}
	onUndo={() => historyController.undo()}
	onRedo={() => historyController.redo()}
/>

{#if review.conflicted}
	<div class="absolute inset-x-4 top-4 z-50 mx-auto max-w-3xl">
		<RevisionConflictAlert onreload={reloadConflict} />
	</div>
{/if}

{#await streamFailure then failed}
	{#if failed}
		<div class="absolute inset-x-4 top-4 z-40 mx-auto max-w-lg">
			<RegionLoadError dependency={reviewWorkspaceLoadKey(data.course!.id, data.studentId)} />
		</div>
	{/if}
{/await}

<ThreePanelWorkspace
	{library}
	{libraryTools}
	{documentTools}
	document={sarifOpen && !viewport.medium ? sarifPanel : documentPane}
	aside={sarifOpen && viewport.medium
		? sarifPanel
		: viewport.medium && commentRailOpen
			? commentRailPane
			: undefined}
	asideLabel={sarifOpen ? m.document_sarif_title() : m.students_table_comments()}
	asideOverflow={sarifOpen ? 'hidden' : 'auto'}
	onAsideCollapse={collapseAside}
	{bar}
	bind:sheetOpen
	bind:libraryOpen
	sheetTitle={m.composer_files_button()}
	initialLeftPercent={data.columnLeftPercent}
	initialAsideWidth={data.asideWidth}
/>

<ReviewWorkspaceDialogs
	{review}
	courseId={data.course!.id}
	courseSlug={data.course!.slug}
	studentId={data.studentId}
	studentSwitcher={data.studentSwitcher}
	documents={session.documents}
	hasMoreDocuments={session.documentNextCursor !== null}
	documentsLoading={session.documentsLoading}
	documentsLoadError={session.documentsLoadError}
	onloadMoreDocuments={() =>
		void session.loadMoreDocuments((input) => refreshRemoteQuery(loadDocumentPage(input)))}
	bind:switcherOpen
	bind:quickOpenOpen
	bind:removal={blockController.removal}
	bind:emailOpen
	bind:publicationTarget
	bind:helpOpen
	onActivateFile={(target) => void blockController.activateFile(target)}
	onReloadConflict={reloadConflict}
/>
