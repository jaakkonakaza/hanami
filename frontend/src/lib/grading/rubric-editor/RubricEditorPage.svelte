<script lang="ts">
	import { goto } from '$app/navigation';
	import { pageTitle } from '$lib/utils/page-title';
	import { m } from '$lib/paraglide/messages';
	import { getLocale } from '$lib/paraglide/runtime';
	import type {
		ExerciseOption,
		Rubric,
		RubricExerciseOption,
		RubricType,
		VersionedRubric
	} from '$lib/grading/rubric-model';
	import { createManualSave } from '$lib/utils/manual-save.svelte';
	import { cn } from '$lib/utils/tailwind';
	import type { RubricEditorNavbarLiveController } from '$lib/navbar/workspace-navbar';
	import { useWorkspaceNavbarController } from '$lib/navbar/workspace-navbar-context.svelte';
	import { getToastState } from '$lib/stores/toast.svelte';
	import ConfirmDialog from '$lib/components/ConfirmDialog.svelte';
	import type {
		ConfigurationFormat,
		ConfigurationValidation
	} from '$lib/components/configuration-editor';
	import EmptyState from '$lib/components/EmptyState.svelte';
	import AppDialog from '$lib/components/AppDialog.svelte';
	import { deleteRubric, saveRubric } from '$lib/grading/rubrics.remote';
	import RubricCategoryList from './RubricCategoryList.svelte';
	import RubricCategoryNavigation from './RubricCategoryNavigation.svelte';
	import LanguageVariantControl from '$lib/grading/LanguageVariantControl.svelte';
	import RubricTypeChooser from './RubricTypeChooser.svelte';
	import RubricUndoBanner from './RubricUndoBanner.svelte';
	import {
		editableRubric,
		missingLanguages,
		normalizedRubric,
		rubricEditorValidation,
		type RubricEditorValidation
	} from '$lib/grading/rubric-editor/rubric-editor';
	import { rubricExerciseMaximumValid } from '$lib/grading/rubric-model';
	import { skeletonRubric } from './skeletons';
	import { RubricEditorState, type RubricUndoFocus } from './rubric-editor-state.svelte';
	import { onDestroy, tick, untrack } from 'svelte';
	import RubricSummaryBar from './RubricSummaryBar.svelte';
	import RubricMatrixEditor from './RubricMatrixEditor.svelte';
	import { gradeTotalMax } from '$lib/grading/rubric';
	import { handleShortcut, shortcuts } from '$lib/utils/keyboard-shortcuts';
	import RubricExerciseSwitcher from './RubricExerciseSwitcher.svelte';
	import Alert from '$lib/components/Alert.svelte';
	import FormField from '$lib/components/FormField.svelte';
	import { RUBRIC_LIMITS, type RubricLimitViolation } from '$lib/grading/rubric-limits';
	import { MAX_GRADING_POINTS } from '$lib/http/points-contract';
	import type { JsonCompletionSchema } from '$lib/editor/json-completion';
	import CodeEditorToggleButton from '$lib/components/CodeEditorToggleButton.svelte';
	import CodeXmlIcon from '@lucide/svelte/icons/code-xml';
	import { getViewport } from '$lib/workspace/viewport.svelte';
	import {
		configurationEditorEntrance,
		waitForConfigurationEditorExit
	} from '$lib/workspace/configuration-workspace';
	import ConfigurationWorkspace from '$lib/workspace/ConfigurationWorkspace.svelte';
	import ToolRailButton from '$lib/workspace/ToolRailButton.svelte';

	type RubricEditorPageData = {
		course: {
			id: number;
			slug: string;
			role: 'STUDENT' | 'ASSISTANT' | 'TEACHER';
			languages: string[];
		} | null;
		exerciseId: number;
		rubric: VersionedRubric | null;
		exercise: ExerciseOption | null;
		exercises: RubricExerciseOption[];
	};

	let { data }: { data: RubricEditorPageData } = $props();
	const toast = getToastState();
	const viewport = getViewport();

	const locale = getLocale();
	const courseId = $derived(data.course?.id ?? 0);
	const slug = $derived(data.course?.slug ?? '');
	const isTeacher = $derived(data.course?.role === 'TEACHER');
	const languages = $derived(data.course?.languages ?? ['en']);
	const listHref = $derived(`/${slug}/grading/rubrics`);
	const isNew = $derived(data.rubric === null);
	/** Only a teacher can start a rubric, so for anyone else a missing rubric is an empty state. */
	const missingRubric = $derived(isNew && !isTeacher);
	const exerciseMaxPoints = $derived(data.exercise?.maxPoints ?? null);
	const exerciseMaxValid = $derived(rubricExerciseMaximumValid(exerciseMaxPoints));
	const templateMaxPoints = $derived.by(() => {
		const maximum = exerciseMaxPoints;
		return rubricExerciseMaximumValid(maximum) ? maximum : 1;
	});
	const exerciseName = $derived(
		data.exercise
			? (data.exercise.name[locale] ?? data.exercise.name.en)
			: m.rubrics_unknown_exercise({ id: data.exerciseId })
	);
	const title = $derived(pageTitle(exerciseName, m.rubrics_title()));

	const initialLanguages = untrack(() => languages);
	const initialRubric = untrack(() => data.rubric);
	/** A brand-new rubric has no categories yet, which is what shows the type chooser below. */
	const initial: Rubric = initialRubric
		? editableRubric(initialRubric.rubric, initialLanguages)
		: { title: '', type: 'points', aggregation: 'sum', categories: [] };
	const editor = new RubricEditorState(initial, initialLanguages, initialRubric?.revision ?? null);
	const validationWithoutErrors: RubricEditorValidation = {
		valid: true,
		titleMissing: false,
		categoryMissing: false,
		categoryTitles: new Set(),
		phraseTexts: new Set(),
		columnTitles: new Set(),
		columnFractions: new Set(),
		levelDescriptors: new Set(),
		gradeScales: new Set(),
		maxPoints: new Set(),
		outputMaxPoints: false,
		phrasePoints: new Set(),
		matrixShape: false,
		limitViolations: new Set()
	};
	const noMissingLanguages = new Set<string>();
	const navbarRubricTitle = $derived(editor.rubric.title);
	const hasType = $derived(editor.typeChosen);
	/** A valid exercise maximum is required before the skeleton can be built, so the chooser waits for it. */
	const showTypeChooser = $derived(isNew && isTeacher && !hasType && exerciseMaxValid);
	const showExerciseMaxBlocker = $derived(isNew && isTeacher && !hasType && !exerciseMaxValid);
	let configurationOpen = $state(false);
	let configurationEditorVisible = $state(false);
	let mobileConfigurationTab = $state<'form' | 'code'>('form');
	let configurationSource = $state<string | null>(null);
	let configurationBaseline = $state<string | null>(null);
	let configurationConflicted = $state(false);
	let configurationObservedModelFingerprint = $state<string | null>(null);
	let ConfigurationEditorPanel = $state<
		typeof import('$lib/components/ConfigurationEditorPanel.svelte').default | null
	>(null);
	let configurationFormat = $state<ConfigurationFormat>();
	let completionSchema = $state<JsonCompletionSchema | undefined>();
	let configurationWorkspaceLoad: Promise<void> | null = null;
	let configurationOpening = false;
	let destroyed = false;
	let rubricStickyHeaderHeight = $state(0);
	let confirmingDelete = $state(false);
	let deleting = $state(false);
	let changeTypeOpen = $state(false);
	let changeTypeTrigger = $state<HTMLButtonElement | null>(null);
	let moreActionsTrigger = $state<HTMLButtonElement | null>(null);
	let exerciseSwitcherReturnFocus = $state<HTMLButtonElement | null>(null);
	let exerciseSwitcherOpen = $state(false);
	let validationVisible = $state(initialRubric !== null);
	const rubricCategoryNavigationTop = $derived(
		`calc(${rubricStickyHeaderHeight}px + var(--spacing) * 5)`
	);
	const outputMatchesExercise = $derived(
		exerciseMaxValid && gradeTotalMax(editor.rubric) === exerciseMaxPoints
	);
	const validation = $derived(rubricEditorValidation(editor.rubric));
	const displayedValidation = $derived(validationVisible ? validation : validationWithoutErrors);
	const limitMessages = $derived(
		[...validation.limitViolations].map((violation) => limitMessage(violation))
	);
	const highlightedFieldErrors = $derived(
		displayedValidation.titleMissing ||
			displayedValidation.categoryTitles.size > 0 ||
			displayedValidation.phraseTexts.size > 0 ||
			displayedValidation.columnTitles.size > 0 ||
			displayedValidation.columnFractions.size > 0 ||
			displayedValidation.levelDescriptors.size > 0 ||
			displayedValidation.gradeScales.size > 0 ||
			displayedValidation.maxPoints.size > 0 ||
			displayedValidation.phrasePoints.size > 0
	);
	const exerciseIndex = $derived(
		data.exercises.findIndex((exercise) => exercise.id === data.exerciseId)
	);

	function ensureConfigurationEditor(): Promise<void> {
		if (ConfigurationEditorPanel && configurationFormat && completionSchema) {
			return Promise.resolve();
		}
		configurationWorkspaceLoad ??= Promise.all([
			import('$lib/components/ConfigurationEditorPanel.svelte'),
			import('./rubric-completions'),
			import('$lib/components/configuration-editor')
		])
			.then(
				([{ default: editorPanel }, { rubricCompletionSchema }, { JSON_CONFIGURATION_FORMAT }]) => {
					ConfigurationEditorPanel = editorPanel;
					configurationFormat = JSON_CONFIGURATION_FORMAT;
					completionSchema = rubricCompletionSchema(untrack(() => languages));
				}
			)
			.finally(() => {
				configurationWorkspaceLoad = null;
			});
		return configurationWorkspaceLoad;
	}

	const manualSave = createManualSave({
		isDirty: () => editor.dirty,
		changeKey: () => editor.fingerprint,
		save,
		discard: () => {
			editor.discard();
			validationVisible = !isNew;
		},
		unsavedMessage: () => m.rubrics_unsaved_navigation()
	});

	async function saveRubricDraft(): Promise<boolean> {
		validationVisible = true;
		if (!outputMatchesExercise || !validation.valid) return false;
		return manualSave.save();
	}

	const navbarController: RubricEditorNavbarLiveController = {
		kind: 'rubric-editor',
		get slug() {
			return slug;
		},
		get exerciseId() {
			return data.exerciseId;
		},
		get rubricTitle() {
			return navbarRubricTitle;
		},
		get exerciseIndex() {
			return exerciseIndex;
		},
		get exerciseCount() {
			return data.exercises.length;
		},
		get missingRubric() {
			return missingRubric;
		},
		get isTeacher() {
			return isTeacher;
		},
		get isNew() {
			return isNew;
		},
		get canChangeType() {
			return hasType;
		},
		get save() {
			return {
				status: manualSave.status,
				saving: manualSave.saving,
				dirty: manualSave.dirty,
				formValid: !isNew || validationVisible ? outputMatchesExercise && validation.valid : true,
				disabled: deleting || confirmingDelete
			};
		},
		previousExercise: () => navigateExercise(-1),
		nextExercise: () => navigateExercise(1),
		openExerciseSwitcher: (trigger) => openExerciseSwitcher(trigger),
		saveRubric: saveRubricDraft,
		discardRubric: () => manualSave.discard(),
		openConfiguration: (trigger) => void openConfiguration(trigger),
		openChangeType: (trigger) => {
			changeTypeTrigger = trigger;
			changeTypeOpen = true;
		},
		openDelete: (trigger) => {
			moreActionsTrigger = trigger;
			confirmingDelete = true;
		}
	};
	useWorkspaceNavbarController(navbarController);

	$effect(() => {
		const action = editor.undoAction;
		if (!action) return;
		const timeout = setTimeout(() => {
			if (editor.undoAction?.id === action.id) editor.undoAction = null;
		}, 8000);
		return () => clearTimeout(timeout);
	});

	onDestroy(() => {
		destroyed = true;
	});

	async function save(): Promise<boolean> {
		if (!outputMatchesExercise || !validation.valid) return false;
		const snapshot = normalizedRubric(editor.rubric);
		const savedFingerprint = JSON.stringify(snapshot);
		try {
			const result = await saveRubric({
				courseId,
				exerciseId: data.exerciseId,
				rubric: snapshot,
				revision: editor.revision
			});
			if (!result.ok) {
				toast.error(m.common_save_failed(), result.detail);
				return false;
			}
			editor.markSaved(snapshot, result.revision);
			if (editor.fingerprint === savedFingerprint) {
				await manualSave.runWithGuardBypassed(() => goto(listHref));
			}
			return true;
		} catch {
			toast.error(m.common_save_failed());
			return false;
		}
	}

	async function removeRubric() {
		if (manualSave.saving || deleting) return;
		deleting = true;
		try {
			if (editor.revision === null) return;
			const result = await deleteRubric({
				courseId,
				exerciseId: data.exerciseId,
				revision: editor.revision
			});
			if (!result.ok) {
				toast.error(m.rubrics_delete_failed(), result.detail);
				return;
			}
			await manualSave.runWithGuardBypassed(() => goto(listHref));
		} catch {
			toast.error(m.rubrics_delete_failed());
		} finally {
			deleting = false;
			confirmingDelete = false;
		}
	}

	async function validateConfiguration(source: string): Promise<ConfigurationValidation<Rubric>> {
		const { validateRubricConfiguration } = await import('./rubric-configuration');
		const result = validateRubricConfiguration(source);
		if (result.valid) return { valid: true, value: result.rubric };
		return {
			valid: false,
			error:
				result.kind === 'json'
					? m.rubrics_configuration_invalid_json({ error: result.error })
					: m.rubrics_configuration_invalid({ error: result.error }),
			diagnostics: result.diagnostics
		};
	}

	const configurationMessages = {
		valid: m.rubrics_configuration_valid(),
		validating: m.rubrics_configuration_validating(),
		unsaved: m.common_unsaved_changes(),
		upload: m.rubrics_configuration_upload(),
		download: m.rubrics_configuration_download(),
		save: m.rubrics_configuration_save(),
		saveFailed: m.common_save_failed(),
		importFailed: m.rubrics_import_failed(),
		syncConflict: m.settings_transfer_sync_conflict(),
		reloadFromModel: m.settings_transfer_reload_from_form(),
		applyToModel: m.settings_transfer_apply_to_form()
	};

	async function openConfiguration(trigger: HTMLButtonElement | null): Promise<void> {
		if (!isTeacher || configurationOpen || configurationOpening) return;
		configurationOpening = true;
		moreActionsTrigger = trigger;
		try {
			await ensureConfigurationEditor();
			if (destroyed) return;
			if (configurationSource === null) {
				configurationSource = JSON.stringify(normalizedRubric(editor.rubric), null, 2);
				configurationBaseline = JSON.stringify(JSON.parse(editor.baseline) as Rubric, null, 2);
			}
			configurationOpen = true;
			mobileConfigurationTab = 'code';
			await tick();
			configurationEditorVisible = true;
			if (trigger) {
				await tick();
				document
					.querySelector<HTMLButtonElement>('#rubric-code-editor-close')
					?.focus({ preventScroll: true });
			}
		} catch {
			if (destroyed) return;
			configurationOpen = false;
			configurationEditorVisible = false;
			mobileConfigurationTab = 'form';
			toast.error(m.toast_save_failed_title(), m.toast_save_failed_body());
		} finally {
			configurationOpening = false;
		}
	}

	async function closeConfiguration(): Promise<void> {
		if (!configurationEditorVisible) return;
		configurationEditorVisible = false;
		await tick();
		await waitForConfigurationEditorExit();
		configurationOpen = false;
		mobileConfigurationTab = 'form';
		configurationSource = null;
		configurationBaseline = null;
		configurationConflicted = false;
		configurationObservedModelFingerprint = null;
		await tick();
		if (moreActionsTrigger?.isConnected) {
			moreActionsTrigger.focus();
		} else {
			document.querySelector<HTMLButtonElement>('#rubric-code-editor-toggle')?.focus();
		}
	}

	function limitMessage(violation: RubricLimitViolation): string {
		switch (violation) {
			case 'bytes':
				return m.rubrics_validation_limit_bytes({ max: RUBRIC_LIMITS.bytes });
			case 'categories':
				return m.rubrics_validation_limit_categories({ max: RUBRIC_LIMITS.categories });
			case 'columns':
				return m.rubrics_validation_limit_columns({ max: RUBRIC_LIMITS.columns });
			case 'phrases':
				return m.rubrics_validation_limit_phrases({ max: RUBRIC_LIMITS.phrases });
			case 'levels':
				return m.rubrics_validation_limit_levels({ max: RUBRIC_LIMITS.levels });
			case 'localized-variants':
				return m.rubrics_validation_limit_languages({
					max: RUBRIC_LIMITS.localizedVariants
				});
			case 'localized-value-chars':
				return m.rubrics_validation_limit_value({
					max: RUBRIC_LIMITS.localizedValueChars
				});
			case 'text-chars':
				return m.rubrics_validation_limit_text({ max: RUBRIC_LIMITS.textChars });
			case 'title-chars':
				return m.rubrics_validation_title_too_long({ max: RUBRIC_LIMITS.titleChars });
			case 'id-chars':
				return m.rubrics_validation_limit_ids({ max: RUBRIC_LIMITS.idChars });
		}
	}

	function navigateExercise(offset: number) {
		const target = data.exercises[exerciseIndex + offset];
		if (target) void goto(`/${slug}/grading/rubrics/${target.id}`);
	}

	function selectExercise(exerciseId: number) {
		if (exerciseId !== data.exerciseId) void goto(`/${slug}/grading/rubrics/${exerciseId}`);
	}

	function openExerciseSwitcher(trigger: HTMLButtonElement | null) {
		exerciseSwitcherReturnFocus = trigger;
		exerciseSwitcherOpen = true;
	}

	function chooseNewRubricType(type: RubricType) {
		editor.useSkeleton(skeletonRubric(type, languages, templateMaxPoints));
	}

	function chooseChangedRubricType(type: RubricType) {
		editor.convertType(type);
		changeTypeOpen = false;
	}

	function undoFocusTarget(focus: RubricUndoFocus): HTMLElement | null {
		switch (focus.kind) {
			case 'category':
				return document.querySelector(
					`[data-category-id="${CSS.escape(focus.id)}"] [data-rubric-category-trigger], [data-criterion-title="${CSS.escape(focus.id)}"]`
				);
			case 'phrase':
				return document.querySelector(`[data-phrase-id="${CSS.escape(focus.id)}"] textarea`);
			case 'matrix-column':
				return document.querySelector(`[data-matrix-column-id="${CSS.escape(focus.id)}"]`);
		}
	}

	async function undo() {
		const focus = editor.undo();
		if (!focus) return;
		await tick();
		undoFocusTarget(focus)?.focus();
	}

	function onWindowKeydown(event: KeyboardEvent) {
		if (event.defaultPrevented) return;
		handleShortcut(event, shortcuts.switchStudent, () => {
			if (exerciseSwitcherOpen) {
				exerciseSwitcherOpen = false;
			} else {
				openExerciseSwitcher(null);
			}
		});
	}
</script>

<svelte:head>
	<title>{title}</title>
</svelte:head>

<svelte:window onkeydown={onWindowKeydown} />

{#snippet rubricForm()}
	<div data-rubric-editor-form class="mx-auto w-full max-w-7xl px-4 pb-10 text-surface-900 md:px-6">
		<div class="space-y-5 pt-5">
			{#if missingRubric}
				<EmptyState title={m.rubrics_exercise_no_rubric()} body={m.rubrics_no_rubric_body()} />
			{:else if showExerciseMaxBlocker}
				<Alert tone="error">
					<p>{m.rubrics_validation_exercise_max_required()}</p>
				</Alert>
			{:else if showTypeChooser}
				<div class="mx-auto w-full max-w-4xl space-y-6 py-6 text-center">
					<div class="space-y-1">
						<h2 class="text-lg font-semibold dark:text-surface-100">{m.rubrics_choose_type()}</h2>
						<p class="text-sm text-surface-700-300">
							{m.rubrics_total({ points: templateMaxPoints })}
						</p>
					</div>
					<RubricTypeChooser onchoose={chooseNewRubricType} />
				</div>
			{:else}
				{#if !exerciseMaxValid}
					<Alert tone="error">
						<p>{m.rubrics_validation_exercise_max_required()}</p>
					</Alert>
				{:else if validationVisible && !validation.valid}
					<Alert tone="error">
						{#if validation.categoryMissing}
							<p>{m.rubrics_validation_category_required()}</p>
						{:else if highlightedFieldErrors}
							<p>{m.rubrics_validation_fix_errors()}</p>
						{/if}
						{#if validation.matrixShape}
							<p>{m.rubrics_validation_matrix_shape()}</p>
						{/if}
						{#if validation.outputMaxPoints}
							<p>{m.rubrics_validation_output_max({ max: MAX_GRADING_POINTS })}</p>
						{/if}
						{#if limitMessages.length > 0}
							<ul class="list-disc space-y-1 pl-5">
								{#each limitMessages as message (message)}
									<li>{message}</li>
								{/each}
							</ul>
						{/if}
					</Alert>
				{/if}

				<div
					class="sticky top-0 z-20 -mx-2 space-y-3 bg-surface-50-950/95 px-2 py-3 backdrop-blur"
					bind:clientHeight={rubricStickyHeaderHeight}
				>
					<div class="grid min-w-0 gap-3 lg:grid-cols-[minmax(18rem,1fr)_auto] lg:items-end">
						<FormField
							id="rubric-title"
							label={m.rubrics_rubric_title_label()}
							error={displayedValidation.titleMissing
								? m.rubrics_validation_title_required()
								: displayedValidation.limitViolations.has('title-chars')
									? m.rubrics_validation_title_too_long({ max: RUBRIC_LIMITS.titleChars })
									: undefined}
						>
							{#snippet children({ id, describedBy })}
								<input
									{id}
									aria-describedby={describedBy}
									aria-invalid={displayedValidation.titleMissing ||
									displayedValidation.limitViolations.has('title-chars')
										? 'true'
										: undefined}
									type="text"
									maxlength={RUBRIC_LIMITS.titleChars}
									bind:value={editor.rubric.title}
									disabled={!isTeacher}
									placeholder={m.rubrics_rubric_title_placeholder()}
									class="input bg-surface-50-950 px-3 py-2 disabled:opacity-50"
								/>
							{/snippet}
						</FormField>
						{#if languages.length > 1}
							<div class="flex min-w-0 items-end justify-end">
								<LanguageVariantControl
									label={m.pages_rubric_language()}
									{languages}
									value={editor.activeLanguage}
									missing={validationVisible
										? missingLanguages(editor.rubric, languages)
										: noMissingLanguages}
									onchange={(language) => (editor.activeLanguage = language)}
								/>
							</div>
						{/if}
					</div>
					<RubricSummaryBar
						rubric={editor.rubric}
						{exerciseMaxPoints}
						{isTeacher}
						onmatchmaximum={() => {
							if (exerciseMaxPoints !== null) editor.matchExerciseMaximum(exerciseMaxPoints);
						}}
						onaggregationchange={(aggregation) => {
							if (exerciseMaxPoints !== null) {
								editor.setAggregation(aggregation, exerciseMaxPoints);
							}
						}}
					/>
				</div>

				{#if editor.rubric.type === 'matrix'}
					<div class="min-w-0">
						<RubricMatrixEditor
							rubric={editor.rubric}
							language={editor.activeLanguage}
							{isTeacher}
							validation={displayedValidation}
							onaddcolumn={() => editor.addMatrixColumn()}
							onremovecolumn={(columnId) => editor.removeMatrixColumn(columnId)}
							onmovecolumn={(index, offset) => editor.moveMatrixColumn(index, offset)}
							onaddcategory={() => editor.addCategory()}
							onremovecategory={(index) => editor.removeCategory(index)}
							onmovecategory={(index, offset) => editor.moveCategory(index, offset)}
							onaddphrase={(category) => editor.addPhrase(category)}
							onmovephrase={(category, index, offset) => editor.movePhrase(category, index, offset)}
							onremovephrase={(category, index) => editor.removePhrase(category, index)}
						/>
					</div>
				{:else}
					<div class="grid items-start gap-5 lg:grid-cols-[11rem_minmax(0,1fr)]">
						<RubricCategoryNavigation
							categories={editor.rubric.categories}
							{locale}
							activeCategoryId={editor.activeCategoryId}
							onselect={(id) => editor.selectCategory(id)}
							stickyTop={rubricCategoryNavigationTop}
						/>
						<RubricCategoryList
							bind:rubric={editor.rubric}
							visibleCategories={editor.visibleCategories}
							query={editor.categoryQuery}
							language={editor.activeLanguage}
							{isTeacher}
							categoryTitleErrors={displayedValidation.categoryTitles}
							phraseTextErrors={displayedValidation.phraseTexts}
							expandedCategories={editor.expandedCategories}
							scrollingToCategoryId={editor.scrollingToCategoryId}
							ontoggle={(id, open) => editor.toggleCategory(id, open)}
							onmove={(index, offset) => editor.moveCategory(index, offset)}
							onremove={(index) => editor.removeCategory(index)}
							onaddphrase={(category) => editor.addPhrase(category)}
							onmovephrase={(category, index, offset) => editor.movePhrase(category, index, offset)}
							onremovephrase={(category, index) => editor.removePhrase(category, index)}
							onaddcategory={() => editor.addCategory()}
							onactive={(id) => (editor.activeCategoryId = id)}
							onsettled={() => (editor.scrollingToCategoryId = null)}
						/>
					</div>
				{/if}
			{/if}
		</div>
	</div>
{/snippet}

{#snippet configurationEditorActions()}
	{#if viewport.wide}
		<CodeEditorToggleButton
			id="rubric-code-editor-close"
			open
			label={m.rubrics_configuration_edit()}
			closeLabel={m.dialog_close()}
			onclick={() => void closeConfiguration()}
		/>
	{/if}
{/snippet}

{#snippet configurationEditor()}
	<div class="h-full min-h-0" transition:configurationEditorEntrance={viewport.wide}>
		{#if ConfigurationEditorPanel}
			<ConfigurationEditorPanel
				title={m.rubrics_configuration_title()}
				generatedSource={JSON.stringify(normalizedRubric(editor.rubric), null, 2)}
				modelFingerprint={JSON.stringify(normalizedRubric(editor.rubric))}
				savedSource={JSON.stringify(JSON.parse(editor.baseline) as Rubric, null, 2)}
				bind:source={configurationSource}
				bind:baseline={configurationBaseline}
				bind:conflicted={configurationConflicted}
				bind:observedModelFingerprint={configurationObservedModelFingerprint}
				format={configurationFormat!}
				filename={`rubric-${data.exerciseId}.json`}
				messages={configurationMessages}
				validate={validateConfiguration}
				{completionSchema}
				fingerprintValue={(rubric) => JSON.stringify(normalizedRubric(rubric))}
				onvalidchange={(rubric) => editor.replaceDraft(rubric)}
				onclose={closeConfiguration}
				showClose={false}
				showRestore={false}
				editorCanShrink
				headerActions={configurationEditorActions}
			/>
		{/if}
	</div>
{/snippet}

{#snippet codeEditorTools()}
	<ToolRailButton
		id="rubric-code-editor-toggle"
		icon={CodeXmlIcon}
		label={configurationOpen ? m.dialog_close() : m.rubrics_configuration_edit()}
		pressed={configurationOpen}
		onclick={(event) => {
			if (configurationOpen) void closeConfiguration();
			else void openConfiguration(event.currentTarget as HTMLButtonElement);
		}}
	/>
{/snippet}

{#if configurationOpen && !viewport.wide}
	<div class="flex h-full min-h-0 flex-col">
		<div
			class="flex shrink-0 border-b border-surface-200-800"
			role="group"
			aria-label={m.rubrics_configuration_edit()}
		>
			<button
				type="button"
				aria-pressed={mobileConfigurationTab === 'form'}
				class={cn(
					'btn flex-1 rounded-none',
					mobileConfigurationTab === 'form' ? 'preset-tonal' : 'hover:preset-tonal'
				)}
				onclick={() => (mobileConfigurationTab = 'form')}
			>
				{m.common_form()}
			</button>
			<button
				type="button"
				aria-pressed={mobileConfigurationTab === 'code'}
				class={cn(
					'btn flex-1 rounded-none',
					mobileConfigurationTab === 'code' ? 'preset-tonal' : 'hover:preset-tonal'
				)}
				onclick={() => (mobileConfigurationTab = 'code')}
			>
				{m.common_code()}
			</button>
			<CodeEditorToggleButton
				id="rubric-code-editor-close"
				open
				label={m.rubrics_configuration_edit()}
				closeLabel={m.dialog_close()}
				class="mx-2 self-center"
				onclick={() => void closeConfiguration()}
			/>
		</div>
		<div
			class={cn('min-h-0 flex-1 overflow-y-auto', mobileConfigurationTab !== 'form' && 'hidden')}
		>
			{@render rubricForm()}
		</div>
		<div
			class={cn('min-h-0 flex-1 overflow-hidden', mobileConfigurationTab !== 'code' && 'hidden')}
		>
			{#if configurationEditorVisible}
				{@render configurationEditor()}
			{/if}
		</div>
	</div>
{:else}
	<ConfigurationWorkspace
		form={rubricForm}
		editor={configurationEditor}
		formLabel={m.rubrics_title()}
		editorLabel={m.rubrics_configuration_title()}
		editorVisible={configurationOpen && configurationEditorVisible}
		formId="rubric-form-panel"
		editorId="rubric-code-panel"
		tools={isTeacher ? codeEditorTools : undefined}
		toolsLabel={m.rubrics_configuration_edit()}
	/>
{/if}

{#if editor.undoAction}
	<RubricUndoBanner message={editor.undoAction.message} onundo={() => void undo()} />
{/if}

{#if confirmingDelete}
	<ConfirmDialog
		title={m.common_delete()}
		description={m.rubrics_delete_confirm()}
		confirmLabel={m.common_delete()}
		danger
		busy={deleting}
		returnFocus={moreActionsTrigger}
		onconfirm={() => void removeRubric()}
		onclose={() => (confirmingDelete = false)}
	/>
{/if}

{#if exerciseSwitcherOpen}
	<RubricExerciseSwitcher
		exercises={data.exercises}
		currentExerciseId={data.exerciseId}
		currentDirty={editor.dirty}
		onselect={selectExercise}
		onclose={() => (exerciseSwitcherOpen = false)}
		returnFocus={exerciseSwitcherReturnFocus}
	/>
{/if}

{#if changeTypeOpen}
	<AppDialog
		title={m.rubrics_change_type()}
		description={m.rubrics_change_type_warning()}
		size="md"
		showClose
		returnFocus={changeTypeTrigger}
		onclose={() => (changeTypeOpen = false)}
	>
		<RubricTypeChooser onchoose={chooseChangedRubricType} />
	</AppDialog>
{/if}
