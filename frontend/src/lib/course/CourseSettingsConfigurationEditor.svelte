<script lang="ts">
	import CodeEditorToggleButton from '$lib/components/CodeEditorToggleButton.svelte';
	import ConfigurationEditorPanel from '$lib/components/ConfigurationEditorPanel.svelte';
	import {
		JSON_CONFIGURATION_FORMAT,
		SEMICOLON_CSV_CONFIGURATION_FORMAT,
		type ConfigurationEditorMessages
	} from '$lib/components/configuration-editor';
	import { m } from '$lib/paraglide/messages';
	import { configurationEditorEntrance } from '$lib/workspace/configuration-workspace';
	import CourseSettingsFormatTabs from './CourseSettingsFormatTabs.svelte';
	import { editableCourseConfigurationCompletionSchema } from './editable-course-configuration-completions';
	import {
		formatEditableCourseConfigurationJson,
		type EditableCourseConfiguration
	} from './editable-course-configuration';
	import type { CourseSettingsEditor } from './model/course-settings-editor.svelte';
	import type { CourseSettingsTransferState } from './model/course-settings-transfer.svelte';

	let {
		transfer,
		editor,
		highlightLanguageOptions,
		wide,
		messages,
		jsonSource = $bindable(),
		jsonBaseline = $bindable(),
		jsonConflicted = $bindable(false),
		jsonObservedModelFingerprint = $bindable(),
		csvSource = $bindable(),
		csvBaseline = $bindable(),
		onOpenJson,
		onOpenCsv,
		onClose
	}: {
		transfer: CourseSettingsTransferState;
		editor: CourseSettingsEditor;
		highlightLanguageOptions: { value: string; label: string }[];
		wide: boolean;
		messages: ConfigurationEditorMessages;
		jsonSource?: string | null;
		jsonBaseline?: string | null;
		jsonConflicted?: boolean;
		jsonObservedModelFingerprint?: string | null;
		csvSource?: string | null;
		csvBaseline?: string | null;
		onOpenJson: () => void;
		onOpenCsv: () => void;
		onClose: () => void;
	} = $props();

	const completionSchema = $derived(
		editor.draft
			? editableCourseConfigurationCompletionSchema(
					editor.draft,
					highlightLanguageOptions.map((option) => option.value)
				)
			: undefined
	);

	function applyJsonDraft(value: EditableCourseConfiguration): void {
		if (editor.applyEditableDraft(value)) return;
		if (editor.draft) jsonSource = formatEditableCourseConfigurationJson(editor.draft);
	}
</script>

<div class="flex h-full min-h-0 flex-col" transition:configurationEditorEntrance={wide}>
	<header class="flex min-h-14 shrink-0 items-stretch gap-3 border-b border-surface-200-800 px-4">
		<CourseSettingsFormatTabs
			active={transfer.kind ?? 'json'}
			csvDisabled={editor.dirty && transfer.kind !== 'csv'}
			onJson={onOpenJson}
			onCsv={onOpenCsv}
		/>
		{#if wide}
			<div class="ml-auto self-center">
				<CodeEditorToggleButton
					id="course-code-editor-close"
					open
					label={m.settings_code_editor()}
					closeLabel={m.dialog_close()}
					onclick={onClose}
				/>
			</div>
		{/if}
	</header>
	<div class="min-h-0 flex-1">
		{#if transfer.kind === 'json' && editor.settings && editor.draft}
			<ConfigurationEditorPanel
				title={m.settings_transfer_json_title()}
				generatedSource={formatEditableCourseConfigurationJson(editor.draft)}
				modelFingerprint={formatEditableCourseConfigurationJson(editor.draft)}
				savedSource={formatEditableCourseConfigurationJson(editor.settings)}
				bind:source={jsonSource}
				bind:baseline={jsonBaseline}
				bind:conflicted={jsonConflicted}
				bind:observedModelFingerprint={jsonObservedModelFingerprint}
				format={JSON_CONFIGURATION_FORMAT}
				filename={`${editor.settings.slug}-settings.json`}
				{messages}
				validate={(source) => transfer.validateJson(source)}
				{completionSchema}
				fingerprintValue={formatEditableCourseConfigurationJson}
				onvalidchange={applyJsonDraft}
				onclose={onClose}
				showHeader={false}
				showRestore={false}
				editorCanShrink
			/>
		{:else if transfer.kind === 'csv' && editor.settings}
			<ConfigurationEditorPanel
				title={m.settings_transfer_csv_title()}
				generatedSource={transfer.graderCsvSource}
				bind:source={csvSource}
				bind:baseline={csvBaseline}
				format={SEMICOLON_CSV_CONFIGURATION_FORMAT}
				filename={`${editor.settings.slug}-graders.csv`}
				{messages}
				validate={(source) => transfer.validateCsv(source)}
				onsave={(csv) => transfer.importFromCsv(csv)}
				onclose={onClose}
				showHeader={false}
				showRestore={false}
				editorCanShrink
			/>
		{/if}
	</div>
</div>
