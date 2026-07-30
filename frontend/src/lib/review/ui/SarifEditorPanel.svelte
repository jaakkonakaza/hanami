<script lang="ts">
	import { onDestroy, tick, untrack } from 'svelte';
	import ConfigurationEditorPanel from '$lib/components/ConfigurationEditorPanel.svelte';
	import {
		SARIF_CONFIGURATION_FORMAT,
		type ConfigurationValidation
	} from '$lib/components/configuration-editor';
	import {
		exportSarifLog,
		importDocumentFromSarifLog,
		serializeDocument,
		type Document,
		type SarifDocumentImport
	} from '$lib/documents/schema';
	import { sourceExcerptContainsRegion, type SourceExcerpt } from '$lib/annotations/annotations';
	import type { ReviewState } from '$lib/review/review-state.svelte';
	import {
		validateHanamiSarif,
		validateSarifFiles,
		type SarifValidationIssue
	} from '$lib/annotations/sarif-validation';
	import {
		sourceExcerptForRegion,
		sourceLanguageForFilename
	} from '$lib/static-code/source-excerpt';
	import { m } from '$lib/paraglide/messages';

	let {
		review,
		source = $bindable<string | null>(null),
		baseline = $bindable<string | null>(null),
		conflicted = $bindable(false),
		observedModelFingerprint = $bindable<string | null>(null),
		onclose,
		showClose = true
	}: {
		review: ReviewState;
		source?: string | null;
		baseline?: string | null;
		conflicted?: boolean;
		observedModelFingerprint?: string | null;
		onclose: () => void;
		showClose?: boolean;
	} = $props();

	const automationId = $derived(
		`course/${review.courseId}/student/${review.studentId}/document/${review.documentId ?? 'draft'}`
	);
	let sourceExcerpts = $state<Record<string, SourceExcerpt>>({});

	function excerptsForDocument(
		document: Document,
		fallbacks: Readonly<Record<string, SourceExcerpt>>
	): Record<string, SourceExcerpt> {
		const excerpts: Record<string, SourceExcerpt> = {};
		for (const [key, annotations] of Object.entries(document.fileAnnotations)) {
			const cached = review.cache.get(key);
			for (const annotation of annotations) {
				const fallback = fallbacks[annotation.id];
				if (fallback && sourceExcerptContainsRegion(fallback, annotation.region)) {
					excerpts[annotation.id] = fallback;
				}
				if (
					cached === undefined ||
					cached === 'loading' ||
					cached === 'error' ||
					cached.kind !== 'code'
				) {
					continue;
				}
				const captured = sourceExcerptForRegion(
					cached.code,
					annotation.region,
					sourceLanguageForFilename(cached.filename)
				);
				if (captured) excerpts[annotation.id] = captured;
			}
		}
		return excerpts;
	}

	function sourceForDocument(
		document: Document,
		fallbacks: Readonly<Record<string, SourceExcerpt>> = sourceExcerpts
	): string {
		return JSON.stringify(
			exportSarifLog(
				serializeDocument(document),
				automationId,
				excerptsForDocument(document, fallbacks)
			),
			null,
			2
		);
	}

	function sourceForImport(imported: SarifDocumentImport): string {
		return sourceForDocument(imported.document, imported.sourceExcerpts);
	}

	function documentSource(): string {
		return sourceForDocument($state.snapshot(review.doc));
	}

	const generatedSource = $derived(documentSource());
	const initialSource = untrack(documentSource);
	let savedSource = $state(initialSource);
	let observedGeneratedSource = initialSource;
	const messages = $derived({
		valid: m.document_sarif_valid(),
		validating: m.document_sarif_validating(),
		unsaved: m.common_unsaved_changes(),
		restore: m.document_sarif_restore(),
		download: m.document_sarif_download(),
		save: m.common_save(),
		saveFailed: m.document_sarif_save_failed(),
		close: m.dialog_close(),
		syncConflict: m.document_sarif_sync_conflict(),
		reloadFromModel: m.document_sarif_reload()
	});

	let appliedToReview = false;

	$effect(() => {
		const nextSource = generatedSource;
		if (nextSource === observedGeneratedSource) return;
		observedGeneratedSource = nextSource;
		if (source === null || baseline === null || source === baseline) savedSource = nextSource;
	});

	function formatIssue(issue: SarifValidationIssue): string {
		return `${issue.path}: ${issue.message}`;
	}

	function invalidJson(error: unknown): ConfigurationValidation<SarifDocumentImport> {
		return {
			valid: false,
			error: m.document_sarif_invalid_json({
				error: error instanceof Error ? error.message : String(error)
			})
		};
	}

	function invalidSarif(error: string): ConfigurationValidation<SarifDocumentImport> {
		return { valid: false, error: m.document_sarif_invalid({ error }) };
	}

	function validate(
		source: string
	):
		| ConfigurationValidation<SarifDocumentImport>
		| Promise<ConfigurationValidation<SarifDocumentImport>> {
		let json: unknown;
		try {
			json = JSON.parse(source);
		} catch (error) {
			return invalidJson(error);
		}

		const profile = validateHanamiSarif(json, automationId);
		if (!profile.valid) return invalidSarif(formatIssue(profile.issue));

		let imported: SarifDocumentImport;
		try {
			imported = importDocumentFromSarifLog(review.studentId, profile.log);
		} catch (error) {
			return invalidSarif(error instanceof Error ? error.message : String(error));
		}

		return validateSarifFiles(profile.log, (ref) => review.loadFile(ref)).then((issue) =>
			issue ? invalidSarif(formatIssue(issue)) : { valid: true as const, value: imported }
		);
	}

	async function save(imported: SarifDocumentImport): Promise<string | null> {
		sourceExcerpts = structuredClone(imported.sourceExcerpts);
		review.replaceDocument(imported.document);
		appliedToReview = true;
		await tick();
		if (!(await review.save())) return m.document_sarif_save_failed();
		appliedToReview = false;
		savedSource = documentSource();
		return null;
	}

	function restoreAppliedDocument(source: string) {
		if (!appliedToReview) return;
		const json = JSON.parse(source);
		const profile = validateHanamiSarif(json, automationId);
		if (profile.valid) {
			const imported = importDocumentFromSarifLog(review.studentId, profile.log);
			sourceExcerpts = structuredClone(imported.sourceExcerpts);
			review.replaceDocument(imported.document);
		}
		appliedToReview = false;
	}

	onDestroy(() => restoreAppliedDocument(baseline ?? savedSource));
</script>

<div class="sarif-editor-panel h-full min-h-0">
	<ConfigurationEditorPanel
		title={m.document_sarif_title()}
		label={m.document_sarif_title()}
		{generatedSource}
		modelFingerprint={generatedSource}
		{savedSource}
		bind:source
		bind:baseline
		bind:conflicted
		bind:observedModelFingerprint
		format={SARIF_CONFIGURATION_FORMAT}
		filename={`hanami-document-${review.documentId ?? 'draft'}.sarif`}
		{messages}
		{validate}
		fingerprintValue={sourceForImport}
		onsave={save}
		onrestore={restoreAppliedDocument}
		{onclose}
		{showClose}
		revertOnClose
		detectModelConflicts
		editorCanShrink
	/>
</div>

<style>
	:global(.sarif-editor-panel .cm-lineNumbers .cm-gutterElement) {
		min-width: 2.5rem;
	}

	:global(.sarif-editor-panel .cm-line) {
		padding-inline: 0.5rem;
	}
</style>
