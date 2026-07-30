<script lang="ts" generics="T">
	import CircleAlertIcon from '@lucide/svelte/icons/circle-alert';
	import CircleCheckIcon from '@lucide/svelte/icons/circle-check';
	import DownloadIcon from '@lucide/svelte/icons/download';
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import RotateCcwIcon from '@lucide/svelte/icons/rotate-ccw';
	import SaveIcon from '@lucide/svelte/icons/save';
	import UploadIcon from '@lucide/svelte/icons/upload';
	import XIcon from '@lucide/svelte/icons/x';
	import { FileUpload } from '@skeletonlabs/skeleton-svelte';
	import type { Snippet } from 'svelte';
	import AppTooltip from '$lib/components/AppTooltip.svelte';
	import CodeEditor from '$lib/editor/CodeEditor.svelte';
	import type { JsonCompletionSchema } from '$lib/editor/json-completion';
	import type {
		ConfigurationEditorActionState,
		ConfigurationEditorMessages,
		ConfigurationFormat,
		ConfigurationValidation
	} from './configuration-editor';
	import { btnPrimary, cn } from '$lib/utils/tailwind';

	let {
		title,
		label = title,
		generatedSource,
		modelFingerprint = generatedSource,
		savedSource = generatedSource,
		source = $bindable<string | null>(null),
		baseline = $bindable<string | null>(null),
		conflicted = $bindable(false),
		observedModelFingerprint = $bindable<string | null>(null),
		format,
		filename,
		messages,
		validate,
		fingerprintValue = (value: T) => JSON.stringify(value),
		onsave,
		onvalidchange,
		onrestore,
		onclose,
		showHeader = true,
		showClose = true,
		showRestore = true,
		editorCanShrink = false,
		revertOnClose = false,
		detectModelConflicts = false,
		headerActions,
		completionSchema,
		actions
	}: {
		title: string;
		label?: string;
		generatedSource: string;
		modelFingerprint?: string;
		/** Last persisted representation, used to rebase the unsaved indicator after external saves. */
		savedSource?: string;
		/** Bind these when the editor may be remounted by tabs or responsive layout changes. */
		source?: string | null;
		baseline?: string | null;
		conflicted?: boolean;
		/** Bind this with source when model changes can happen while the editor is unmounted. */
		observedModelFingerprint?: string | null;
		format: ConfigurationFormat;
		filename: string;
		messages: ConfigurationEditorMessages;
		validate: (source: string) => ConfigurationValidation<T> | Promise<ConfigurationValidation<T>>;
		fingerprintValue?: (value: T) => string;
		onsave?: (value: T) => Promise<string | null>;
		onvalidchange?: (value: T) => void;
		onrestore?: (baselineSource: string) => void;
		onclose: () => void;
		showHeader?: boolean;
		showClose?: boolean;
		showRestore?: boolean;
		editorCanShrink?: boolean;
		revertOnClose?: boolean;
		/** Prevent saving stale source after the backing model changes independently. */
		detectModelConflicts?: boolean;
		headerActions?: Snippet;
		completionSchema?: JsonCompletionSchema;
		actions?: Snippet<[ConfigurationEditorActionState]>;
	} = $props();

	type ValidationState = {
		source: string;
		pending: boolean;
		result: ConfigurationValidation<T> | null;
	};

	let observedSavedSource = '';
	let appliedFingerprint = '';
	let initialized = false;
	let saving = $state(false);
	let saveError = $state('');
	let uploadKey = $state(0);
	let lastLiveSource = '';
	let conflictingValue = $state.raw<T | null>(null);
	let validationState = $state.raw<ValidationState>({ source: '', pending: true, result: null });
	const editorLanguage = $derived(format.language);
	const downloadContentType = $derived(format.contentType);
	const fileAccept = $derived(format.accept);
	const currentSource = $derived(source ?? generatedSource);
	const currentBaseline = $derived(baseline ?? savedSource);
	const pending = $derived(validationState.source !== currentSource || validationState.pending);
	const validation = $derived(
		validationState.source === currentSource ? validationState.result : null
	);
	const valid = $derived(!pending && validation?.valid === true);
	const dirty = $derived(currentSource !== currentBaseline);
	const actionState = $derived({ source: currentSource, valid, pending, saving });
	const diagnostics = $derived(validation && !validation.valid ? validation.diagnostics : []);

	$effect(() => {
		const nextSource = generatedSource;
		const nextFingerprint = modelFingerprint;
		if (!initialized) {
			source ??= nextSource;
			baseline ??= savedSource;
			if (
				(onvalidchange || detectModelConflicts) &&
				observedModelFingerprint !== null &&
				observedModelFingerprint !== nextFingerprint &&
				currentSource !== nextSource
			) {
				conflicted = true;
			}
			observedModelFingerprint = nextFingerprint;
			observedSavedSource = savedSource;
			initialized = true;
			return;
		}
		if (nextFingerprint === observedModelFingerprint) return;
		observedModelFingerprint = nextFingerprint;
		if (nextFingerprint === appliedFingerprint) return;
		if (
			currentSource !== currentBaseline &&
			(!onvalidchange || pending || validation?.valid !== true)
		) {
			if (onvalidchange || detectModelConflicts) conflicted = true;
			return;
		}
		source = nextSource;
	});

	$effect(() => {
		const nextSavedSource = savedSource;
		if (!initialized || nextSavedSource === observedSavedSource) return;
		const sourceMatchesSavedModel =
			validation?.valid === true && fingerprintValue(validation.value) === modelFingerprint;
		observedSavedSource = nextSavedSource;
		baseline = nextSavedSource;
		if (currentSource === currentBaseline || sourceMatchesSavedModel) {
			source = nextSavedSource;
		}
	});

	function acceptLiveResult(currentSource: string, result: ConfigurationValidation<T>) {
		if (!result.valid || !onvalidchange || currentSource === lastLiveSource) return;
		lastLiveSource = currentSource;
		appliedFingerprint = fingerprintValue(result.value);
		if (conflicted) {
			if (appliedFingerprint === modelFingerprint) {
				conflicted = false;
				conflictingValue = null;
			} else {
				conflictingValue = result.value;
			}
			return;
		}
		onvalidchange(result.value);
	}

	$effect(() => {
		const sourceToValidate = currentSource;
		const outcome = validate(sourceToValidate);
		let cancelled = false;

		if (outcome instanceof Promise) {
			validationState = { source: sourceToValidate, pending: true, result: null };
			void outcome.then(
				(result) => {
					if (!cancelled && currentSource === sourceToValidate) {
						validationState = { source: sourceToValidate, pending: false, result };
						acceptLiveResult(sourceToValidate, result);
					}
				},
				() => {
					if (!cancelled && currentSource === sourceToValidate) {
						validationState = {
							source: sourceToValidate,
							pending: false,
							result: { valid: false, error: messages.importFailed ?? messages.saveFailed }
						};
					}
				}
			);
		} else {
			validationState = { source: sourceToValidate, pending: false, result: outcome };
			acceptLiveResult(sourceToValidate, outcome);
		}

		return () => {
			cancelled = true;
		};
	});

	function restore() {
		onrestore?.(currentBaseline);
		source = currentBaseline;
		conflicted = false;
		conflictingValue = null;
		lastLiveSource = '';
		saveError = '';
	}

	function reloadFromModel() {
		source = generatedSource;
		conflicted = false;
		conflictingValue = null;
		lastLiveSource = '';
		saveError = '';
	}

	function applyToModel() {
		if (!onvalidchange || conflictingValue === null) return;
		const value = conflictingValue;
		conflicted = false;
		conflictingValue = null;
		lastLiveSource = '';
		onvalidchange(value);
	}

	function close() {
		if (saving) return;
		if (revertOnClose) onrestore?.(currentBaseline);
		onclose();
	}

	function download() {
		const blob = new Blob([currentSource], { type: downloadContentType });
		const href = URL.createObjectURL(blob);
		const anchor = document.createElement('a');
		anchor.href = href;
		anchor.download = filename;
		anchor.click();
		URL.revokeObjectURL(href);
	}

	async function upload(file: File | undefined) {
		if (!file) return;
		saveError = '';
		try {
			source = await file.text();
		} catch {
			saveError = messages.importFailed ?? messages.saveFailed;
		} finally {
			uploadKey += 1;
		}
	}

	export async function save(): Promise<boolean> {
		if (!dirty) return true;
		if (!onsave || !validation?.valid || pending || conflicted || saving) return false;
		const sourceAtSave = currentSource;
		const savedValue = validation.value;
		appliedFingerprint = fingerprintValue(savedValue);
		saving = true;
		saveError = '';
		try {
			const error = await onsave(savedValue);
			if (error) {
				saveError = error;
				return false;
			} else {
				baseline = sourceAtSave;
			}
		} catch {
			saveError = messages.saveFailed;
			return false;
		} finally {
			saving = false;
		}
		return true;
	}
</script>

<section class="flex h-full min-h-0 flex-col bg-surface-50-950" aria-label={title}>
	{#if showHeader}
		<header class="flex min-h-14 items-stretch gap-3 border-b border-surface-200-800 px-4">
			<div class="min-w-0 self-center">
				<h2 class="truncate font-semibold text-surface-950-50">{title}</h2>
				<p class="text-xs text-surface-600-400">{format.language.toUpperCase()}</p>
			</div>
			<div class="ml-auto flex min-w-0 items-center gap-2">
				{@render headerActions?.()}
			</div>
			{#if showClose}
				<button
					type="button"
					class="touch-target btn-icon self-center preset-tonal btn-icon-sm"
					aria-label={messages.close ?? title}
					title={messages.close ?? title}
					disabled={saving}
					onclick={close}
				>
					<XIcon class="size-4" aria-hidden="true" />
				</button>
			{/if}
		</header>
	{/if}

	<div class={cn('flex-1 overflow-hidden', editorCanShrink ? 'min-h-0' : 'min-h-72')}>
		<CodeEditor
			code={currentSource}
			language={editorLanguage}
			{label}
			{diagnostics}
			{completionSchema}
			onCodeChange={(code) => {
				source = code;
				saveError = '';
			}}
		/>
	</div>

	<footer class="flex min-w-0 items-center gap-3 border-t border-surface-200-800 p-3">
		<div
			class="flex min-w-0 flex-1 items-center gap-2 overflow-hidden text-xs leading-relaxed"
			aria-live="polite"
			aria-atomic="true"
		>
			{#if conflicted}
				<CircleAlertIcon class="size-4 shrink-0 text-warning-700 dark:text-warning-400" />
				<span class="min-w-0 truncate text-warning-800 dark:text-warning-300">
					{messages.syncConflict ?? messages.unsaved}
				</span>
			{:else if pending}
				<LoaderIcon class="size-4 shrink-0 animate-spin text-surface-500" />
				<span class="text-surface-800-200">{messages.validating}</span>
			{:else if validation?.valid}
				<CircleCheckIcon class="size-4 shrink-0 text-success-900 dark:text-success-300" />
				<span class="text-success-900 dark:text-success-300">{messages.valid}</span>
			{:else if validation}
				<CircleAlertIcon class="size-4 shrink-0 text-error-700 dark:text-error-400" />
				<span class="min-w-0 truncate text-error-700 dark:text-error-400">
					{validation.error}
				</span>
			{/if}
			{#if dirty && valid}
				<span class="badge shrink-0 preset-tonal-warning">{messages.unsaved}</span>
			{/if}
			{#if saveError}
				<span class="min-w-0 truncate text-error-700 dark:text-error-400">{saveError}</span>
			{/if}
		</div>
		<div class="ml-auto flex shrink-0 items-center gap-1">
			{#if conflicted}
				<AppTooltip text={messages.reloadFromModel ?? messages.restore ?? messages.unsaved}>
					{#snippet trigger(attributes)}
						<span {...attributes} class="inline-flex">
							<button
								type="button"
								onclick={reloadFromModel}
								aria-label={messages.reloadFromModel ?? messages.restore ?? messages.unsaved}
								class="touch-target btn-icon preset-tonal btn-sm"
							>
								<RotateCcwIcon class="size-4" aria-hidden="true" />
							</button>
						</span>
					{/snippet}
				</AppTooltip>
				{#if onvalidchange}
					<AppTooltip text={messages.applyToModel ?? messages.save}>
						{#snippet trigger(attributes)}
							<span {...attributes} class="inline-flex">
								<button
									type="button"
									onclick={applyToModel}
									disabled={conflictingValue === null}
									aria-label={messages.applyToModel ?? messages.save}
									class={cn(btnPrimary, 'touch-target btn-icon btn-sm')}
								>
									<SaveIcon class="size-4" aria-hidden="true" />
								</button>
							</span>
						{/snippet}
					</AppTooltip>
				{/if}
			{/if}
			{#if showRestore && dirty && !conflicted && messages.restore}
				<AppTooltip text={messages.restore}>
					{#snippet trigger(attributes)}
						<span {...attributes} class="inline-flex">
							<button
								type="button"
								onclick={restore}
								disabled={saving}
								aria-label={messages.restore}
								class="touch-target btn-icon preset-tonal btn-sm"
							>
								<RotateCcwIcon class="size-4" aria-hidden="true" />
							</button>
						</span>
					{/snippet}
				</AppTooltip>
			{/if}
			{@render actions?.(actionState)}
			{#if messages.upload}
				{#key uploadKey}
					<FileUpload
						class="inline-flex"
						accept={fileAccept}
						maxFiles={1}
						allowDrop={false}
						disabled={saving}
						onFileAccept={({ files }) => void upload(files[0])}
					>
						<FileUpload.HiddenInput />
						<AppTooltip text={messages.upload}>
							{#snippet trigger(attributes)}
								<span {...attributes} class="inline-flex">
									<FileUpload.Trigger
										type="button"
										aria-label={messages.upload}
										class="touch-target btn-icon preset-tonal btn-sm"
									>
										<UploadIcon class="size-4" aria-hidden="true" />
									</FileUpload.Trigger>
								</span>
							{/snippet}
						</AppTooltip>
					</FileUpload>
				{/key}
			{/if}
			<AppTooltip text={messages.download}>
				{#snippet trigger(attributes)}
					<span {...attributes} class="inline-flex">
						<button
							type="button"
							onclick={download}
							aria-label={messages.download}
							class="touch-target btn-icon preset-tonal btn-sm"
						>
							<DownloadIcon class="size-4" aria-hidden="true" />
						</button>
					</span>
				{/snippet}
			</AppTooltip>
			{#if onsave && dirty}
				<AppTooltip text={messages.save}>
					{#snippet trigger(attributes)}
						<span {...attributes} class="inline-flex">
							<button
								type="button"
								onclick={save}
								disabled={saving || !valid || conflicted}
								aria-label={messages.save}
								class={cn(btnPrimary, 'touch-target btn-icon btn-sm')}
							>
								{#if saving}
									<LoaderIcon class="size-4 animate-spin" aria-hidden="true" />
								{:else}
									<SaveIcon class="size-4" aria-hidden="true" />
								{/if}
							</button>
						</span>
					{/snippet}
				</AppTooltip>
			{/if}
		</div>
	</footer>
</section>
