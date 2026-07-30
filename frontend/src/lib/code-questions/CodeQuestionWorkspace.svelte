<script lang="ts">
	import { beforeNavigate, goto } from '$app/navigation';
	import { rebaseAplusUrl } from '$lib/aplus/url';
	import { onDestroy, onMount, tick, untrack } from 'svelte';
	import { SvelteMap } from 'svelte/reactivity';
	import FilesIcon from '@lucide/svelte/icons/files';
	import LinkIcon from '@lucide/svelte/icons/link';
	import TrashIcon from '@lucide/svelte/icons/trash-2';
	import ConfirmDialog from '$lib/components/ConfirmDialog.svelte';
	import FormField from '$lib/components/FormField.svelte';
	import RevisionConflictAlert from '$lib/components/RevisionConflictAlert.svelte';
	import CodeBlock from '$lib/files/CodeBlock.svelte';
	import CodeBlockSkeleton from '$lib/files/CodeBlockSkeleton.svelte';
	import Comment from '$lib/annotations/Comment.svelte';
	import AnnotationRail from '$lib/annotations/AnnotationRail.svelte';
	import {
		AnnotationNavigationController,
		provideAnnotationNavigation
	} from '$lib/annotations/annotation-navigation.svelte';
	import WorkspaceShell from '$lib/workspace/WorkspaceShell.svelte';
	import AppDrawer from '$lib/components/AppDrawer.svelte';
	import type { WorkspacePanelDefinition } from '$lib/workspace/workspace-shell';
	import {
		annotationId,
		contentHtml,
		contentMarkdown,
		isEmptyAnnotation,
		newAnnotation,
		regionOf,
		setContentFromHtml,
		setContentFromMarkdown,
		type Annotation
	} from '$lib/annotations/annotations';
	import { Autosaver } from '$lib/review/autosaver.svelte';
	import { m } from '$lib/paraglide/messages';
	import type { Course } from '$lib/course/model/course';
	import type {
		CodeQuestion,
		CodeQuestionAnnotations,
		CodeQuestionDetail,
		CodeQuestionFileManifest,
		CodeQuestionFilesChanged,
		LoadedCodeQuestionFile
	} from './model';
	import {
		addCodeQuestionFiles,
		deleteCodeQuestion,
		deleteCodeQuestionFile,
		loadCodeQuestionFile,
		updateCodeQuestion
	} from './code-questions.remote';
	import {
		CODE_QUESTION_DEFAULT_RETENTION_DAYS,
		CODE_QUESTION_MAX_FILES,
		CODE_QUESTION_MAX_TITLE_CHARS,
		CODE_QUESTION_RETENTION_DAYS,
		type CodeQuestionRetentionDays
	} from './constants';
	import { getOptionalToastState } from '$lib/stores/toast.svelte';
	import { getSaveStatusState } from '$lib/stores/save-status.svelte';
	import { guardUnsavedNavigation } from '$lib/navigation/unsaved-navigation';
	import { CodeQuestionPersistence } from './code-question-persistence.svelte';
	import type { CodeQuestionSaveInput } from './code-question-persistence.svelte';
	import { codeQuestionTitleProblem, type CodeQuestionTitleProblem } from './schema';
	import { commentPlacement, EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
	import { getViewport } from '$lib/workspace/viewport.svelte';
	import { getUserPreferencesState } from '$lib/settings/user-preferences-state.svelte';
	import { cookieStore } from '$lib/utils/cookie-store';
	import { AnnotationRailEditorController } from '$lib/annotations/annotation-editor-focus';
	import SanitizedHtml from '$lib/html/SanitizedHtml.svelte';
	import { sanitizeEditorHtml } from '$lib/html/sanitized-html';
	import CodeQuestionFilesPanel from './CodeQuestionFilesPanel.svelte';
	import { scrollToElement } from '$lib/utils/scroll';

	type FileMutationResult =
		| ({ status: 'saved' } & CodeQuestionFilesChanged)
		| { status: 'conflict' };

	type FileLoadState =
		| { status: 'loading'; promise: Promise<LoadedCodeQuestionFile> }
		| { status: 'error' };

	type WorkspaceServices = {
		loadFile: (input: {
			courseId: number;
			requestId: string;
			fileId: string;
		}) => PromiseLike<LoadedCodeQuestionFile>;
		update: (
			input: CodeQuestionSaveInput & { expectedUpdatedAtMillis: number }
		) => Promise<{ status: 'saved'; updatedAtMillis: number } | { status: 'conflict' }>;
		deleteFile: (input: {
			courseId: number;
			requestId: string;
			fileId: string;
			expectedUpdatedAtMillis: number;
		}) => Promise<FileMutationResult>;
		delete: (input: {
			courseId: number;
			requestId: string;
			expectedUpdatedAtMillis: number;
		}) => Promise<{ status: 'deleted' } | { status: 'conflict' }>;
	};

	let {
		course,
		detail,
		initialFile = null,
		aplusUrl = '',
		initialFilePanePercent = 22,
		initialCommentRailWidth = 400,
		services = {
			loadFile: (input) => loadCodeQuestionFile(input),
			update: (input) => updateCodeQuestion(input),
			deleteFile: (input) => deleteCodeQuestionFile(input),
			delete: (input) => deleteCodeQuestion(input)
		}
	}: {
		course: Course;
		detail: CodeQuestionDetail;
		initialFile?: LoadedCodeQuestionFile | null | Promise<LoadedCodeQuestionFile | null>;
		aplusUrl?: string;
		initialFilePanePercent?: number;
		initialCommentRailWidth?: number;
		services?: WorkspaceServices;
	} = $props();
	let mounted = $state(false);
	onMount(() => {
		primeFileLoads(files);
		mounted = true;
	});

	let title = $state(untrack(() => detail.summary.title));
	let retentionDays = $state<CodeQuestionRetentionDays>(untrack(() => retentionFor(detail)));
	let files = $state<CodeQuestionFileManifest[]>(untrack(() => [...detail.files]));
	let selectedFileId = $state(untrack(() => detail.files[0]?.id ?? ''));
	const fileLoads = new SvelteMap<string, FileLoadState>();
	let editRevision = $state(0);
	let conflictReloading = false;
	let allowNavigation: string | null = null;
	let deleting = $state(false);
	let deleteBusy = $state(false);
	let deleteTrigger = $state<HTMLButtonElement | null>(null);
	let removingFile = $state<CodeQuestionFileManifest | null>(null);
	let removeFileBusy = $state(false);
	let filesSheetOpen = $state(false);
	let addFilesInput = $state<HTMLInputElement | null>(null);
	const annotationsByFile = $state<CodeQuestionAnnotations>(
		untrack(() => questionsToAnnotations(detail))
	);
	const toast = getOptionalToastState();
	const userPreferences = getUserPreferencesState();
	const viewport = getViewport();
	const commentsInRail = $derived(
		commentPlacement(userPreferences?.preferences ?? EMPTY_USER_PREFERENCES, viewport.wide) ===
			'rail'
	);
	const annotationNavigation = provideAnnotationNavigation(new AnnotationNavigationController());
	const railEditors = new AnnotationRailEditorController((id) =>
		railEntries.some((entry) => entry.id === id)
	);
	const saveStatus = getSaveStatusState();
	const addFileFields = addCodeQuestionFiles.fields;
	let titleError = $derived(titleProblemMessage(codeQuestionTitleProblem(title)));
	let annotationCounts = $derived(
		Object.fromEntries(
			Object.entries(annotationsByFile).map(([fileId, annotations]) => [
				fileId,
				annotations.filter((annotation) => !isEmptyAnnotation(annotation)).length
			])
		)
	);
	let railEntries = $derived(
		Object.entries(annotationsByFile).flatMap(([fileId, annotations]) => {
			const file = files.find((candidate) => candidate.id === fileId);
			return annotations.map((annotation) => ({
				id: annotationId(annotation),
				sourceContext: `${file?.path ?? ''}:${regionOf(annotation).startLine}`,
				fileId,
				annotation,
				focus: detail.editable ? () => railEditors.focus(annotationId(annotation)) : undefined
			}));
		})
	);
	let addFilesError = $derived(
		detail.editable
			? (addFileFields.files.issues()?.[0]?.message ?? addFileFields.issues()?.[0]?.message)
			: undefined
	);
	let participantPageUrl = $derived(
		detail.summary.participantPageUrl
			? rebaseAplusUrl(aplusUrl, detail.summary.participantPageUrl)
			: ''
	);
	let studentLabel = $derived(
		detail.summary.studentName ||
			detail.summary.studentUsername ||
			`A+ ${detail.summary.studentUserId}`
	);
	const autosaver = new Autosaver(800);
	const touchWorkspace = () => {
		editRevision += 1;
	};
	const persistence = new CodeQuestionPersistence(
		untrack(() => detail.summary.updatedAtMillis),
		saveStatus,
		() => ({
			fingerprint: String(editRevision),
			input: {
				courseId: course.id,
				requestId: detail.summary.id,
				title,
				retentionDays,
				questions: serializeQuestions(annotationsByFile)
			}
		}),
		(input) => services.update(input),
		() => autosaver.schedule(() => void saveWorkspace())
	);
	autosaver.attach({
		enabled: () => detail.editable,
		fingerprint: () => String(editRevision),
		onChange: () => {
			persistence.markUnsaved();
			autosaver.schedule(() => void saveWorkspace());
		}
	});

	function titleProblemMessage(problem: CodeQuestionTitleProblem | null): string | undefined {
		switch (problem) {
			case 'required':
				return m.code_questions_title_required();
			case 'too_long':
				return m.code_questions_title_too_long();
			case 'unsafe':
				return m.code_questions_title_unsafe();
			default:
				return undefined;
		}
	}

	function saveWorkspace(): Promise<boolean> {
		if (titleError) {
			saveStatus.value = 'unsaved';
			return Promise.resolve(false);
		}
		return persistence.save();
	}

	function retentionFor(value: CodeQuestionDetail): CodeQuestionRetentionDays {
		const days = Math.round(
			(value.summary.expiresAtMillis - value.summary.createdAtMillis) / 86_400_000
		);
		return CODE_QUESTION_RETENTION_DAYS.includes(days as CodeQuestionRetentionDays)
			? (days as CodeQuestionRetentionDays)
			: CODE_QUESTION_DEFAULT_RETENTION_DAYS;
	}

	function questionsToAnnotations(value: CodeQuestionDetail): CodeQuestionAnnotations {
		const byFile: CodeQuestionAnnotations = Object.fromEntries(
			value.files.map((file) => [file.id, []])
		);
		for (const question of value.questions) {
			const annotation = newAnnotation(question.region, { id: question.id });
			setContentFromMarkdown(annotation, question.markdown);
			byFile[question.fileId]?.push(annotation);
		}
		return byFile;
	}

	function serializeQuestions(value: CodeQuestionAnnotations): CodeQuestion[] {
		return Object.entries(value).flatMap(([fileId, annotations]) =>
			annotations
				.filter((annotation) => !isEmptyAnnotation(annotation))
				.map((annotation) => ({
					id: annotationId(annotation),
					fileId,
					region: regionOf(annotation),
					markdown: contentMarkdown(annotation)
				}))
		);
	}

	function updateAnnotationContent(fileId: string, annotationIdToUpdate: string, content: string) {
		const annotation = annotationsByFile[fileId]?.find(
			(candidate) => annotationId(candidate) === annotationIdToUpdate
		);
		if (annotation) {
			setContentFromHtml(annotation, content);
			touchWorkspace();
		}
	}

	function deleteAnnotation(fileId: string, id: string): void {
		annotationsByFile[fileId] = (annotationsByFile[fileId] ?? []).filter(
			(annotation) => annotationId(annotation) !== id
		);
		railEditors.forget(id);
		touchWorkspace();
	}

	function onRailFocusOut(
		event: FocusEvent,
		entry: { fileId: string; id: string; annotation: Annotation }
	): void {
		railEditors.handleFocusOut(
			event,
			entry.id,
			() => {
				const annotation = annotationsByFile[entry.fileId]?.find(
					(candidate) => annotationId(candidate) === entry.id
				);
				return annotation ? isEmptyAnnotation(annotation) : false;
			},
			() => deleteAnnotation(entry.fileId, entry.id)
		);
	}

	$effect(() => {
		const cleanups = railEntries.map((entry) =>
			annotationNavigation.registerSourceActivator(entry.id, async () => {
				await showFile(entry.fileId);
			})
		);
		return () => cleanups.forEach((cleanup) => cleanup());
	});

	function reloadConflict(): void {
		conflictReloading = true;
		window.location.reload();
	}

	async function copyShareLink(): Promise<void> {
		try {
			await navigator.clipboard.writeText(location.href);
			toast?.success(m.code_questions_copied());
		} catch {
			toast?.error(m.code_questions_copy_failed());
		}
	}

	function markConflict(): void {
		persistence.conflicted = true;
		saveStatus.value = 'conflict';
	}

	function applyFilesChanged(changed: CodeQuestionFilesChanged): void {
		const previousIds = new Set(files.map((file) => file.id));
		files = changed.files;
		if (mounted) primeFileLoads(changed.files);
		for (const file of files) annotationsByFile[file.id] ??= [];
		persistence.adoptRevision(changed.updatedAtMillis);
		if (!files.some((file) => file.id === selectedFileId)) {
			selectedFileId = files.find((file) => !previousIds.has(file.id))?.id ?? files[0]?.id ?? '';
		}
	}

	async function flushPendingChanges(): Promise<boolean> {
		autosaver.cancel();
		if (persistence.conflicted) return false;
		if (!['unsaved', 'saving', 'error'].includes(saveStatus.value)) return true;
		return flushBeforeNavigation();
	}

	/** File actions save the question first, so an invalid title blocks them from a panel that
	 *  cannot show the reason. Focus is the only path back to the field holding the error. */
	async function revealTitleError(): Promise<void> {
		filesSheetOpen = false;
		await tick();
		const input = document.getElementById('code-question-title');
		if (!(input instanceof HTMLInputElement)) return;
		input.scrollIntoView({ block: 'nearest' });
		input.focus();
	}

	const addFilesFromForm: Parameters<typeof addCodeQuestionFiles.enhance>[0] = async (form) => {
		try {
			if (titleError) {
				await revealTitleError();
				return;
			}
			if (!(await flushPendingChanges())) return;
			const submitted = await form.submit();
			if (!submitted) return;
			const result = form.result;
			if (result?.status === 'conflict') {
				markConflict();
				return;
			}
			if (result?.status === 'saved') {
				const addedFile = result.files.find(
					(file: CodeQuestionFileManifest) => !files.some((existing) => existing.id === file.id)
				);
				applyFilesChanged(result);
				if (addedFile) await showFile(addedFile.id);
			}
		} finally {
			const fileInput = form.element.querySelector<HTMLInputElement>('input[type="file"]');
			if (fileInput) fileInput.value = '';
		}
	};

	async function confirmRemoveFile(): Promise<void> {
		if (!removingFile || removeFileBusy) return;
		if (titleError) {
			removingFile = null;
			await revealTitleError();
			return;
		}
		removeFileBusy = true;
		try {
			if (!(await flushPendingChanges())) return;
			const removedFileId = removingFile.id;
			const result = await services.deleteFile({
				courseId: course.id,
				requestId: detail.summary.id,
				fileId: removedFileId,
				expectedUpdatedAtMillis: persistence.revision
			});
			if (result.status === 'conflict') {
				markConflict();
				return;
			}
			delete annotationsByFile[removedFileId];
			applyFilesChanged(result);
			removeFileBusy = false;
			removingFile = null;
			await tick();
			document
				.querySelector<HTMLButtonElement>(
					`button[data-code-question-file="${CSS.escape(selectedFileId)}"]`
				)
				?.focus();
		} catch {
			toast?.error(m.code_questions_remove_file_failed());
		} finally {
			removeFileBusy = false;
		}
	}

	async function confirmDelete(): Promise<void> {
		if (deleteBusy) return;
		deleteBusy = true;
		try {
			autosaver.cancel();
			const result = await services.delete({
				courseId: course.id,
				requestId: detail.summary.id,
				expectedUpdatedAtMillis: persistence.revision
			});
			if (result.status === 'conflict') {
				markConflict();
				return;
			}
			persistence.conflicted = false;
			saveStatus.value = 'idle';
			deleteBusy = false;
			deleting = false;
			await tick();
			const destination = new URL(`/${course.slug}/code-questions`, location.href).href;
			allowNavigation = destination;
			await goto(destination);
		} catch {
			toast?.error(m.code_questions_delete_failed());
		} finally {
			deleteBusy = false;
		}
	}

	async function flushBeforeNavigation(): Promise<boolean> {
		do {
			autosaver.cancel();
			if (!(await saveWorkspace())) return false;
		} while (saveStatus.value === 'unsaved' || saveStatus.value === 'saving');
		return saveStatus.value === 'saved' || saveStatus.value === 'idle';
	}

	beforeNavigate((navigation) => {
		const destination = navigation.to?.url.href ?? null;
		if (destination && destination === allowNavigation) {
			allowNavigation = null;
			return;
		}
		if (conflictReloading) return;
		if (persistence.conflicted) {
			navigation.cancel();
			return;
		}
		if (
			detail.editable &&
			destination &&
			['unsaved', 'saving', 'error'].includes(saveStatus.value)
		) {
			navigation.cancel();
			void flushBeforeNavigation().then((saved) => {
				if (!saved) return;
				allowNavigation = destination;
				void goto(destination);
			});
			return;
		}
		guardUnsavedNavigation(navigation, saveStatus.value);
	});

	onDestroy(() => {
		autosaver.cancel();
		railEditors.dispose();
	});

	function primeFileLoad(fileId: string, useInitial = true): FileLoadState {
		const existing = fileLoads.get(fileId);
		if (existing) return existing;
		const initial = untrack(() => initialFile);
		const promise =
			useInitial && fileId === detail.files[0]?.id && initial
				? Promise.resolve(initial).then(
						(file) =>
							file ??
							services.loadFile({
								courseId: course.id,
								requestId: detail.summary.id,
								fileId
							})
					)
				: Promise.resolve(
						services.loadFile({
							courseId: course.id,
							requestId: detail.summary.id,
							fileId
						})
					);
		const state: FileLoadState = { status: 'loading', promise };
		fileLoads.set(fileId, state);
		void promise.catch(() => {
			if (fileLoads.get(fileId) === state) fileLoads.set(fileId, { status: 'error' });
		});
		return state;
	}

	function primeFileLoads(candidates: CodeQuestionFileManifest[]): void {
		for (const file of candidates) primeFileLoad(file.id);
	}

	async function showFile(fileId: string): Promise<void> {
		selectedFileId = fileId;
		filesSheetOpen = false;
		if (fileLoads.get(fileId)?.status === 'error') primeFileLoad(fileId, false);
		await tick();
		scrollToElement(`code-question-file-${fileId}`, { offset: 8 });
	}

	async function retryFile(fileId: string): Promise<void> {
		fileLoads.delete(fileId);
		primeFileLoad(fileId, false);
		await tick();
		scrollToElement(`code-question-file-${fileId}`, { offset: 8 });
	}
</script>

{#snippet fileContent(file: LoadedCodeQuestionFile)}
	<div
		id="code-question-file-{file.id}"
		class="overflow-hidden rounded-lg border border-surface-300-700 bg-surface-50-950"
		onfocusin={() => (selectedFileId = file.id)}
	>
		<div class="border-b border-surface-300-700 px-4 py-2 font-mono text-xs text-surface-700-300">
			{file.path}
		</div>
		<CodeBlock
			lines={file.lines}
			bind:annotations={annotationsByFile[file.id]}
			fileKey={file.id}
			annotatable={detail.editable}
			allowAnnotationStaffOnly={false}
			onAnnotationContentChange={(id, content) => updateAnnotationContent(file.id, id, content)}
			onAnnotationsChange={touchWorkspace}
			pointerSelectionComments
			collapseTemplateBlocks={false}
			externalAnnotationIds={commentsInRail
				? new Set((annotationsByFile[file.id] ?? []).map(annotationId))
				: new Set<string>()}
			highlightedAnnotationId={annotationNavigation.selectedId}
			onAnnotationActivate={(id) => void annotationNavigation.revealRailEntry(id, { focus: true })}
		/>
	</div>
{/snippet}

{#snippet fileLoading(file: CodeQuestionFileManifest)}
	<div
		id="code-question-file-{file.id}"
		class="overflow-hidden rounded-lg border border-surface-300-700 bg-surface-50-950"
		aria-busy="true"
	>
		<div class="border-b border-surface-300-700 px-4 py-2 font-mono text-xs text-surface-700-300">
			{file.path}
		</div>
		<CodeBlockSkeleton lines={Math.min(Math.max(file.lineCount, 8), 40)} />
	</div>
{/snippet}

{#snippet fileError(file: CodeQuestionFileManifest)}
	<div
		id="code-question-file-{file.id}"
		class="flex items-center justify-between gap-3 rounded-lg border border-error-500/40 bg-error-500/10 p-4 text-error-700-300"
	>
		<span>{m.code_questions_file_failed()}</span>
		<button
			type="button"
			class="btn shrink-0 preset-tonal btn-sm"
			onclick={() => void retryFile(file.id)}
		>
			{m.common_retry()}
		</button>
	</div>
{/snippet}

{#snippet filesPanel()}
	<CodeQuestionFilesPanel
		{files}
		{selectedFileId}
		{annotationCounts}
		editable={detail.editable}
		adding={addCodeQuestionFiles.pending > 0}
		addError={addFilesError}
		onAdd={() => addFilesInput?.click()}
		onSelect={(fileId) => void showFile(fileId)}
		onRemove={(file) => (removingFile = file)}
	/>
{/snippet}

{#snippet fileFromClient(file: CodeQuestionFileManifest)}
	{@const state = fileLoads.get(file.id)}
	{#if mounted && state?.status === 'loading'}
		{#await state.promise}
			{@render fileLoading(file)}
		{:then loaded}
			{@render fileContent(loaded)}
		{:catch}
			{@render fileError(file)}
		{/await}
	{:else if mounted && state?.status === 'error'}
		{@render fileError(file)}
	{:else}
		{@render fileLoading(file)}
	{/if}
{/snippet}

{#snippet codePanel()}
	<div
		data-code-question-content
		class="h-full overflow-y-auto overscroll-y-contain p-3 pb-[calc(5rem+env(safe-area-inset-bottom))] sm:p-5 sm:pb-[calc(5rem+env(safe-area-inset-bottom))] md:pb-5"
	>
		<p class="mb-3 text-sm text-surface-700-300">
			{detail.editable ? m.code_questions_workspace_hint() : m.code_questions_read_only()}
		</p>
		{#if files.length > 0}
			<div class="space-y-5">
				{#each files as file (file.id)}
					{#if initialFile && !(initialFile instanceof Promise) && initialFile.id === file.id}
						{@render fileContent(initialFile)}
					{:else}
						{@render fileFromClient(file)}
					{/if}
				{/each}
			</div>
		{:else}
			<p class="p-8 text-center text-surface-600-400">{m.code_questions_no_file()}</p>
		{/if}
	</div>
{/snippet}

{#snippet railComment(item: (typeof railEntries)[number])}
	{#if detail.editable}
		<div onfocusout={(event) => onRailFocusOut(event, item)}>
			<Comment
				annotation={item.annotation}
				registerEditor={(getEditor) => railEditors.register(item.id, getEditor)}
				deleteComment={() => deleteAnnotation(item.fileId, item.id)}
				allowStaffOnly={false}
				onContentChange={(content) => updateAnnotationContent(item.fileId, item.id, content)}
			/>
		</div>
	{:else}
		<div class="rounded-lg border border-surface-300-700 bg-surface-50-950 p-3 shadow-sm">
			<SanitizedHtml html={sanitizeEditorHtml(contentHtml(item.annotation))} />
		</div>
	{/if}
{/snippet}

{#snippet commentsPanel()}
	<AnnotationRail
		label={m.code_questions_questions()}
		entries={railEntries}
		content={railComment}
	/>
{/snippet}

{#snippet mobileWorkspace()}
	<div
		class="fixed inset-x-4 bottom-[calc(1rem+env(safe-area-inset-bottom))] z-30 flex justify-center md:hidden"
	>
		<button
			type="button"
			class="btn preset-tonal shadow-lg"
			onclick={() => (filesSheetOpen = true)}
		>
			<FilesIcon class="size-4" aria-hidden="true" />
			{m.code_questions_files()}
		</button>
	</div>
	<AppDrawer bind:open={filesSheetOpen} title={m.code_questions_files()}>
		{#if filesSheetOpen}
			{@render filesPanel()}
		{/if}
	</AppDrawer>
{/snippet}

<div class="flex h-full min-h-0 flex-col overflow-hidden bg-surface-50-950">
	<header class="z-20 shrink-0 border-b border-surface-300-700 bg-surface-50-950 px-4 py-3">
		<div
			class="mx-auto grid max-w-screen-2xl grid-cols-1 items-end gap-3 sm:grid-cols-[minmax(0,1fr)_10rem_auto]"
		>
			{#if detail.editable}
				<h2 class="sr-only">{title || m.code_questions_question()}</h2>
				<FormField
					id="code-question-title"
					label={m.code_questions_request_title()}
					error={titleError}
					class="min-w-0"
				>
					{#snippet children({ id, describedBy })}
						<input
							{id}
							class="input font-semibold"
							aria-describedby={describedBy}
							aria-invalid={titleError ? 'true' : undefined}
							bind:value={title}
							oninput={touchWorkspace}
							maxlength={CODE_QUESTION_MAX_TITLE_CHARS}
							required
						/>
					{/snippet}
				</FormField>
				<FormField id="code-question-retention" label={m.code_questions_retention()}>
					{#snippet children({ id, describedBy })}
						<select
							{id}
							class="select w-full"
							aria-describedby={describedBy}
							bind:value={retentionDays}
							onchange={touchWorkspace}
						>
							<option value={1}>{m.code_questions_retention_1()}</option>
							<option value={7}>{m.code_questions_retention_7()}</option>
							<option value={30}>{m.code_questions_retention_30()}</option>
							<option value={90}>{m.code_questions_retention_90()}</option>
							<option value={180}>{m.code_questions_retention_180()}</option>
						</select>
					{/snippet}
				</FormField>
			{:else}
				<div class="min-w-0 sm:col-span-2">
					<h2 class="font-semibold text-surface-950-50">{title}</h2>
					<a
						class="text-sm text-primary-900 hover:underline dark:text-primary-200"
						href={participantPageUrl || undefined}
						target="_blank"
						rel="noopener noreferrer"
					>
						{studentLabel}
					</a>
				</div>
			{/if}
			<div class="flex items-center justify-end gap-2">
				<button
					class="btn preset-tonal"
					type="button"
					aria-label={m.code_questions_copy()}
					title={m.code_questions_copy()}
					onclick={() => void copyShareLink()}
				>
					<LinkIcon class="size-4" />
					<span class="hidden min-[480px]:inline">{m.code_questions_copy()}</span>
				</button>
				<button
					class="btn preset-tonal-error"
					type="button"
					aria-label={m.common_delete()}
					title={m.common_delete()}
					onclick={() => (deleting = true)}
					{@attach (node) => {
						deleteTrigger = node;
						return () => {
							if (deleteTrigger === node) deleteTrigger = null;
						};
					}}
				>
					<TrashIcon class="size-4" />
					<span class="hidden min-[480px]:inline">{m.common_delete()}</span>
				</button>
			</div>
		</div>
		{#if persistence.conflicted}
			<div class="mx-auto mt-3 max-w-screen-2xl">
				<RevisionConflictAlert onreload={reloadConflict} />
			</div>
		{/if}
	</header>

	{#if detail.editable}
		<form
			class="contents"
			{...addCodeQuestionFiles.enhance(addFilesFromForm)}
			enctype="multipart/form-data"
		>
			<input {...addFileFields.courseId.as('hidden', course.id)} />
			<input {...addFileFields.requestId.as('hidden', detail.summary.id)} />
			<input {...addFileFields.expectedUpdatedAtMillis.as('hidden', persistence.revision)} />
			<input
				{...addFileFields.files.as('file multiple')}
				id="code-question-add-files"
				class="sr-only"
				type="file"
				multiple
				disabled={addCodeQuestionFiles.pending > 0 || files.length >= CODE_QUESTION_MAX_FILES}
				onchange={(event) => event.currentTarget.form?.requestSubmit()}
				{@attach (node) => {
					addFilesInput = node;
					return () => {
						if (addFilesInput === node) addFilesInput = null;
					};
				}}
			/>
		</form>
	{/if}

	<WorkspaceShell
		class="mx-auto w-full max-w-screen-2xl"
		mobile={mobileWorkspace}
		panels={[
			{
				id: 'code-question-files',
				label: m.code_questions_files(),
				content: filesPanel,
				overflow: 'hidden',
				size: {
					initial: initialFilePanePercent,
					default: 22,
					min: 14,
					max: 45,
					unit: 'percent',
					onPersist: (value) => cookieStore.set('code-question-files-percent', value.toString())
				}
			},
			{
				id: 'code-question-code',
				label: m.code_questions_workspace_hint(),
				content: codePanel,
				overflow: 'hidden'
			},
			{
				id: 'code-question-comments',
				label: m.code_questions_questions(),
				content: commentsPanel,
				visible: commentsInRail,
				overflow: 'hidden',
				size: {
					initial: initialCommentRailWidth,
					default: 400,
					min: 280,
					max: 640,
					unit: 'px',
					onPersist: (value) => cookieStore.set('code-question-comments-width', value.toString())
				}
			}
		] satisfies WorkspacePanelDefinition[]}
	/>
</div>

{#if deleting}
	<ConfirmDialog
		title={m.code_questions_delete_title()}
		description={m.code_questions_delete_body()}
		confirmLabel={m.code_questions_delete_confirm()}
		danger
		busy={deleteBusy}
		returnFocus={deleteTrigger}
		onconfirm={() => void confirmDelete()}
		onclose={() => {
			if (!deleteBusy) deleting = false;
		}}
	/>
{/if}

{#if removingFile}
	<ConfirmDialog
		title={m.code_questions_remove_file_title()}
		description={m.code_questions_remove_file_body({ path: removingFile.path })}
		confirmLabel={m.code_questions_remove_file_confirm()}
		danger
		busy={removeFileBusy}
		onconfirm={() => void confirmRemoveFile()}
		onclose={() => {
			if (!removeFileBusy) removingFile = null;
		}}
	/>
{/if}
