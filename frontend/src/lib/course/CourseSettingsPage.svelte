<script lang="ts">
	import CodeXmlIcon from '@lucide/svelte/icons/code-xml';
	import { goto, invalidate } from '$app/navigation';
	import { resolve } from '$app/paths';
	import { onDestroy, tick, untrack } from 'svelte';
	import { courseSettingsLoadKey } from '$lib/navigation/load-keys';
	import type { CourseSettingsNavbarLiveController } from '$lib/navbar/workspace-navbar';
	import { useWorkspaceNavbarController } from '$lib/navbar/workspace-navbar-context.svelte';
	import { m } from '$lib/paraglide/messages';
	import { getToastState } from '$lib/stores/toast.svelte';
	import { createManualSave } from '$lib/utils/manual-save.svelte';
	import { scrollToElement } from '$lib/utils/scroll';
	import { getViewport } from '$lib/workspace/viewport.svelte';
	import { waitForConfigurationEditorExit } from '$lib/workspace/configuration-workspace';
	import ConfigurationWorkspace from '$lib/workspace/ConfigurationWorkspace.svelte';
	import ToolRailButton from '$lib/workspace/ToolRailButton.svelte';
	import CourseDetailsSettings from './CourseDetailsSettings.svelte';
	import CourseDeletionSettings from './CourseDeletionSettings.svelte';
	import CourseGraderSettings from './CourseGraderSettings.svelte';
	import CourseIntegrationSettings from './CourseIntegrationSettings.svelte';
	import CourseSettingsNav from './CourseSettingsNav.svelte';
	import CourseTagSettings from './CourseTagSettings.svelte';
	import CourseTemplateSettings from './CourseTemplateSettings.svelte';
	import type {
		ConfiguredGraderView,
		CourseGrader,
		TemplateCatalogStatus,
		VersionedCourseConfiguration
	} from './course-configuration-models';
	import { courseSettingsPageServices } from './course-settings-page-services';
	import type { CourseConfigurationTransferError } from './configuration-transfer';
	import { formatEditableCourseConfigurationJson } from './editable-course-configuration';
	import { courseSettingsScrollSpy } from './course-settings-scroll-spy';
	import { COURSE_SETTINGS_SECTION_IDS } from './course-settings-sections';
	import { CourseSettingsEditor } from './model/course-settings-editor.svelte';
	import { CourseSettingsOperations } from './model/course-settings-operations.svelte';
	import { CourseSettingsTransferState } from './model/course-settings-transfer.svelte';

	let {
		course,
		initialSettings,
		initialStaff,
		draftContext,
		highlightLanguageOptions,
		docsUrl
	}: {
		course: { id: number; name: string } | null;
		initialSettings: VersionedCourseConfiguration | null;
		initialStaff: ConfiguredGraderView[];
		draftContext: {
			ltiLoginUrl: string | null;
			templateStatus: TemplateCatalogStatus | null;
		};
		highlightLanguageOptions: { value: string; label: string }[];
		docsUrl: string | null;
	} = $props();

	const toast = getToastState();
	const viewport = getViewport();
	const editor = new CourseSettingsEditor(
		untrack(() => initialSettings),
		untrack(() => initialStaff),
		(count) => confirm(m.settings_tag_claims_remove_confirm({ count }))
	);
	const refreshPageData = () =>
		course ? invalidate(courseSettingsLoadKey(course.id)) : Promise.resolve();
	const operations = new CourseSettingsOperations(
		editor,
		courseSettingsPageServices,
		{
			error: (detail) => toast.error(m.toast_save_failed_title(), detail),
			conflict: () => toast.error(m.settings_conflict_title(), m.settings_conflict_body()),
			invalidEmail: () => toast.error(m.settings_graders_email_invalid())
		},
		refreshPageData
	);
	onDestroy(() => operations.close());
	const transfer = new CourseSettingsTransferState(
		() => editor.draft,
		new Set(untrack(() => highlightLanguageOptions.map((option) => option.value))),
		courseSettingsPageServices,
		{
			jsonError: transferErrorMessage,
			csvInvalid: m.settings_transfer_invalid_csv(),
			csvUnavailableTags: m.settings_transfer_unavailable_tags(),
			operationFailed: m.toast_save_failed_body()
		},
		(settings) => operations.applyImported(settings)
	);
	let configurationEditorVisible = $state(false);
	let configurationTrigger = $state<HTMLButtonElement | null>(null);
	let jsonSource = $state<string | null>(null);
	let jsonBaseline = $state<string | null>(null);
	let jsonConflicted = $state(false);
	let jsonObservedModelFingerprint = $state<string | null>(null);
	let csvSource = $state<string | null>(null);
	let csvBaseline = $state<string | null>(null);
	let activeSettingsSectionId =
		$state<(typeof COURSE_SETTINGS_SECTION_IDS)[number]>('settings-general');
	let scrollingToSettingsSectionId = $state<string | null>(null);
	let ConfigurationEditor = $state<
		typeof import('./CourseSettingsConfigurationEditor.svelte').default | null
	>(null);
	let configurationEditorLoad: Promise<void> | null = null;

	$effect(() => editor.sync(initialSettings, initialStaff));

	function ensureConfigurationEditor(): Promise<void> {
		if (ConfigurationEditor) return Promise.resolve();
		configurationEditorLoad ??= import('./CourseSettingsConfigurationEditor.svelte')
			.then(({ default: component }) => {
				ConfigurationEditor = component;
			})
			.finally(() => {
				configurationEditorLoad = null;
			});
		return configurationEditorLoad;
	}

	const manualSave = createManualSave({
		isDirty: () => editor.dirty,
		changeKey: () => editor.fingerprint,
		save: () => operations.save(),
		discard: () => editor.discard(initialStaff),
		unsavedMessage: () => m.settings_unsaved_navigation()
	});
	const navbarController: CourseSettingsNavbarLiveController = {
		kind: 'course-settings',
		get showControls() {
			return editor.settings !== null && editor.draft !== null;
		},
		get codeEditorOpen() {
			return transfer.kind !== null;
		},
		get save() {
			return {
				status: manualSave.status,
				saving: manualSave.saving,
				dirty: manualSave.dirty,
				formValid: editor.valid,
				disabled: false
			};
		},
		saveSettings: () => manualSave.save(),
		discardSettings: () => manualSave.discard(),
		openCodeEditor: (trigger) => void openJsonTransfer(trigger),
		closeCodeEditor: () => void closeTransfer()
	};
	useWorkspaceNavbarController(navbarController);

	function transferErrorMessage(error: CourseConfigurationTransferError): string {
		switch (error) {
			case 'invalid_json':
				return m.settings_transfer_invalid_json();
			case 'unsupported_highlight_language':
				return m.settings_transfer_unsupported_highlight_language();
		}
	}

	async function openCsvTransfer(): Promise<void> {
		if (editor.dirty) return;
		try {
			await ensureConfigurationEditor();
			if (csvSource === null) {
				await transfer.openCsv();
				csvSource = transfer.graderCsvSource;
				csvBaseline = transfer.graderCsvSource;
			} else {
				transfer.showCsv();
			}
			await tick();
			configurationEditorVisible = true;
			selectSettingsSection('settings-graders');
			if (viewport.wide) {
				await tick();
				scrollToElement('settings-graders', { offset: 16 });
			}
		} catch (error) {
			toast.error(
				m.toast_save_failed_title(),
				error instanceof Error ? error.message : m.settings_transfer_csv_load_failed()
			);
		}
	}

	async function openJsonTransfer(trigger: HTMLButtonElement | null = null): Promise<void> {
		if (transfer.kind === null) configurationTrigger = trigger;
		try {
			await ensureConfigurationEditor();
			if (jsonSource === null && editor.draft) {
				jsonSource = formatEditableCourseConfigurationJson(editor.draft);
				jsonBaseline = editor.settings
					? formatEditableCourseConfigurationJson(editor.settings)
					: jsonSource;
			}
			transfer.openJson();
			await tick();
			configurationEditorVisible = true;
			if (trigger) {
				await tick();
				document
					.querySelector<HTMLButtonElement>('#course-code-editor-close')
					?.focus({ preventScroll: true });
			}
		} catch {
			toast.error(m.toast_save_failed_title(), m.toast_save_failed_body());
		}
	}

	async function closeTransfer(): Promise<void> {
		if (!configurationEditorVisible) return;
		configurationEditorVisible = false;
		await tick();
		await waitForConfigurationEditorExit();
		transfer.close();
		jsonSource = null;
		jsonBaseline = null;
		jsonConflicted = false;
		jsonObservedModelFingerprint = null;
		csvSource = null;
		csvBaseline = null;
		await tick();
		if (configurationTrigger?.isConnected) {
			configurationTrigger.focus();
		} else {
			document.querySelector<HTMLButtonElement>('#course-code-editor-toggle')?.focus();
		}
		configurationTrigger = null;
	}

	function selectSettingsSection(id: string): void {
		if (!COURSE_SETTINGS_SECTION_IDS.includes(id as (typeof COURSE_SETTINGS_SECTION_IDS)[number]))
			return;
		activeSettingsSectionId = id as (typeof COURSE_SETTINGS_SECTION_IDS)[number];
		scrollingToSettingsSectionId = id;
	}

	const transferMessages = {
		valid: m.settings_transfer_valid(),
		validating: m.settings_transfer_validating(),
		unsaved: m.common_unsaved_changes(),
		download: m.settings_transfer_download(),
		upload: m.settings_transfer_upload(),
		save: m.settings_transfer_replace(),
		saveFailed: m.toast_save_failed_body(),
		syncConflict: m.settings_transfer_sync_conflict(),
		reloadFromModel: m.settings_transfer_reload_from_form(),
		applyToModel: m.settings_transfer_apply_to_form()
	};

	async function deleteCourse(): Promise<void> {
		if (!(await operations.delete())) return;
		await manualSave.runWithGuardBypassed(() => goto(resolve('/')));
	}
</script>

{#snippet settingsForm()}
	<div class="@container/settings-form w-full">
		<div
			class="mx-auto grid w-full max-w-6xl gap-6 px-4 pb-6 transition-[grid-template-columns] duration-200 ease-out motion-reduce:transition-none md:grid-cols-[3.5rem_minmax(0,1fr)] md:px-8 md:pb-10 @5xl/settings-form:grid-cols-[12rem_minmax(0,1fr)]"
		>
			<h2 class="sr-only">{m.nav_settings()}</h2>
			<CourseSettingsNav
				activeSectionId={activeSettingsSectionId}
				onselect={selectSettingsSection}
			/>
			<div
				class="min-w-0 space-y-6 pt-3"
				use:courseSettingsScrollSpy={{
					sectionIds: COURSE_SETTINGS_SECTION_IDS,
					lockedId: scrollingToSettingsSectionId,
					onactive: (id) => {
						activeSettingsSectionId = id as (typeof COURSE_SETTINGS_SECTION_IDS)[number];
					},
					onsettled: () => {
						scrollingToSettingsSectionId = null;
					}
				}}
			>
				<CourseDetailsSettings
					draft={editor.draft!}
					nameError={editor.nameValid ? '' : m.settings_name_required()}
					onUpdate={(patch) => editor.update(patch)}
					onLanguagesChange={(languages) => editor.setLanguages(languages)}
				/>
				<CourseTemplateSettings
					draft={editor.draft!}
					{highlightLanguageOptions}
					status={draftContext.templateStatus}
					dirty={editor.dirty}
					refreshing={operations.isBusy('templates')}
					refreshPhase={operations.phase('templates')}
					extensionsError={editor.templateExtensionsValid
						? ''
						: m.settings_template_extensions_invalid()}
					exclusionsError={editor.templateExclusionsValid
						? ''
						: m.settings_template_exclusions_invalid()}
					onUpdate={(templates) => editor.update({ templates })}
					onHighlightLanguagesChange={(highlightLanguages) => editor.update({ highlightLanguages })}
					onRefresh={() => course && void operations.refreshTemplates(course.id)}
				/>
				<CourseTagSettings
					draft={editor.draft!}
					dirty={editor.dirty}
					refreshing={operations.isBusy('tags')}
					refreshPhase={operations.phase('tags')}
					onVisibleTagsChange={(tags) => editor.setVisibleTags(tags)}
					onRefresh={() => void operations.refreshTags()}
				/>
				<CourseGraderSettings
					draft={editor.draft!}
					staff={editor.staff}
					adding={operations.isBusy('grader')}
					onAddByEmail={(email) => operations.addGrader(email)}
					onRemove={(userId) => editor.removeGrader(userId)}
					onUpdate={(userId: number, patch: Partial<CourseGrader>) =>
						editor.updateGrader(userId, patch)}
				/>
				<CourseIntegrationSettings
					courseConfigUrl={editor.draft!.courseConfigUrl}
					courseConfigUrlError={editor.courseConfigUrlValid
						? ''
						: m.settings_course_config_url_invalid()}
					ltiLoginUrl={draftContext.ltiLoginUrl}
					{docsUrl}
					onCourseConfigUrlChange={(value) =>
						editor.update({ courseConfigUrl: value.trim() || null })}
				/>
				<CourseDeletionSettings
					courseName={editor.draft!.name}
					busy={operations.isBusy('deletion')}
					disabled={editor.dirty}
					onDelete={deleteCourse}
				/>
			</div>
		</div>
	</div>
{/snippet}

{#snippet configurationEditor()}
	{#if ConfigurationEditor}
		<ConfigurationEditor
			{transfer}
			{editor}
			{highlightLanguageOptions}
			wide={viewport.wide}
			messages={transferMessages}
			bind:jsonSource
			bind:jsonBaseline
			bind:jsonConflicted
			bind:jsonObservedModelFingerprint
			bind:csvSource
			bind:csvBaseline
			onOpenJson={() => void openJsonTransfer()}
			onOpenCsv={() => void openCsvTransfer()}
			onClose={() => void closeTransfer()}
		/>
	{/if}
{/snippet}

{#snippet codeEditorTools()}
	<ToolRailButton
		id="course-code-editor-toggle"
		icon={CodeXmlIcon}
		label={transfer.kind !== null ? m.dialog_close() : m.settings_code_editor()}
		pressed={transfer.kind !== null}
		onclick={(event) => {
			if (transfer.kind !== null) void closeTransfer();
			else void openJsonTransfer(event.currentTarget as HTMLButtonElement);
		}}
	/>
{/snippet}

{#if editor.settings && editor.draft}
	{#if transfer.kind !== null && !viewport.wide}
		<div class="h-full min-h-0 overflow-hidden">
			{#if configurationEditorVisible}
				{@render configurationEditor()}
			{/if}
		</div>
	{:else}
		<ConfigurationWorkspace
			form={settingsForm}
			editor={configurationEditor}
			formLabel={m.nav_settings()}
			editorLabel={transfer.kind === 'csv'
				? m.settings_transfer_csv_title()
				: m.settings_transfer_json_title()}
			editorVisible={transfer.kind !== null && configurationEditorVisible}
			tools={codeEditorTools}
			toolsLabel={m.settings_code_editor()}
		/>
	{/if}
{/if}
