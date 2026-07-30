<script lang="ts">
	import CodeEditorToggleButton from '$lib/components/CodeEditorToggleButton.svelte';
	import ConfigurationEditorPanel from '$lib/components/ConfigurationEditorPanel.svelte';
	import {
		JSON_CONFIGURATION_FORMAT,
		SEMICOLON_CSV_CONFIGURATION_FORMAT,
		type ConfigurationEditorMessages
	} from '$lib/components/configuration-editor';
	import { m } from '$lib/paraglide/messages';
	import CourseSettingsFormatTabs from './CourseSettingsFormatTabs.svelte';
	import type { NewCourseDraftState } from './model/new-course-draft-state.svelte';
	import {
		formatNewCourseConfiguration,
		formatNewCourseGraderCsv,
		validateNewCourseConfiguration,
		validateNewCourseGraderCsv,
		type EditableNewCourseConfiguration
	} from './new-course-configuration-transfer';

	let {
		state: draft,
		highlightLanguages,
		onclose
	}: {
		state: NewCourseDraftState;
		highlightLanguages: string[];
		onclose: () => void | Promise<void>;
	} = $props();
	let format = $state<'json' | 'csv'>('json');
	let jsonSource = $state<string | null>(null);
	let jsonBaseline = $state<string | null>(null);
	let jsonConflicted = $state(false);
	let jsonModelFingerprint = $state<string | null>(null);
	let csvSource = $state<string | null>(null);
	let csvBaseline = $state<string | null>(null);
	let csvEditor = $state<{ save: () => Promise<boolean> } | null>(null);

	const messages: ConfigurationEditorMessages = {
		valid: m.settings_transfer_valid(),
		validating: m.settings_transfer_validating(),
		unsaved: m.common_unsaved_changes(),
		download: m.settings_transfer_download(),
		upload: m.settings_transfer_upload(),
		save: m.settings_transfer_replace(),
		saveFailed: m.toast_save_failed_body(),
		importFailed: m.toast_save_failed_body(),
		syncConflict: m.settings_transfer_sync_conflict(),
		reloadFromModel: m.settings_transfer_reload_from_form(),
		applyToModel: m.settings_transfer_apply_to_form()
	};

	function applyConfiguration(value: EditableNewCourseConfiguration): void {
		draft.slug = value.slug;
		draft.name = value.name;
		draft.setLanguages(value.languages);
		draft.highlightLanguages = value.highlightLanguages;
		draft.courseConfigUrl = value.courseConfigUrl ?? '';
		draft.setVisibleTags(value.visibleTagSlugs);
		draft.listed = value.listed;
	}

	export async function flush(): Promise<boolean> {
		return format !== 'csv' || !csvEditor ? true : csvEditor.save();
	}
</script>

<section
	class="flex h-full min-h-0 flex-col overflow-hidden bg-surface-50-950"
	aria-label={m.settings_code_editor()}
>
	<header class="flex min-h-14 shrink-0 items-stretch gap-3 border-b border-surface-200-800 px-4">
		<CourseSettingsFormatTabs
			active={format}
			onJson={() => (format = 'json')}
			onCsv={() => (format = 'csv')}
		/>
		<div class="ml-auto self-center">
			<CodeEditorToggleButton
				id="new-course-code-editor-close"
				open
				label={m.settings_code_editor()}
				closeLabel={m.dialog_close()}
				class="max-lg:hidden"
				onclick={() => void onclose()}
			/>
		</div>
	</header>
	<div class="min-h-0 flex-1">
		{#if format === 'json'}
			<ConfigurationEditorPanel
				title={m.settings_transfer_json_title()}
				generatedSource={formatNewCourseConfiguration(draft)}
				modelFingerprint={formatNewCourseConfiguration(draft)}
				savedSource={formatNewCourseConfiguration(draft)}
				bind:source={jsonSource}
				bind:baseline={jsonBaseline}
				bind:conflicted={jsonConflicted}
				bind:observedModelFingerprint={jsonModelFingerprint}
				format={JSON_CONFIGURATION_FORMAT}
				filename={`${draft.slug || 'course'}-settings.json`}
				{messages}
				validate={(source) => validateNewCourseConfiguration(source, draft, highlightLanguages)}
				fingerprintValue={(value) => `${JSON.stringify(value, null, 2)}\n`}
				onvalidchange={applyConfiguration}
				onclose={() => undefined}
				showHeader={false}
				showClose={false}
				showRestore={false}
				editorCanShrink
			/>
		{:else}
			<ConfigurationEditorPanel
				bind:this={csvEditor}
				title={m.settings_transfer_csv_title()}
				generatedSource={formatNewCourseGraderCsv(draft)}
				savedSource={formatNewCourseGraderCsv(draft)}
				bind:source={csvSource}
				bind:baseline={csvBaseline}
				format={SEMICOLON_CSV_CONFIGURATION_FORMAT}
				filename={`${draft.slug || 'course'}-graders.csv`}
				{messages}
				validate={(source) => validateNewCourseGraderCsv(source, draft)}
				onsave={(rows) => draft.replaceGraders(rows)}
				onclose={() => undefined}
				showHeader={false}
				showClose={false}
				showRestore={false}
				editorCanShrink
			/>
		{/if}
	</div>
</section>
