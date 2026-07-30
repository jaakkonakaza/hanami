<script lang="ts">
	import RefreshCwIcon from '@lucide/svelte/icons/refresh-cw';
	import ActionHint from '$lib/components/ActionHint.svelte';
	import FormField from '$lib/components/FormField.svelte';
	import MultiSelectCombobox from '$lib/components/MultiSelectCombobox.svelte';
	import SettingsToggleRow from '$lib/components/SettingsToggleRow.svelte';
	import { m } from '$lib/paraglide/messages';
	import { APP_TIME_ZONE } from '$lib/utils/date';
	import { cn } from '$lib/utils/tailwind';
	import { courseSettingsSectionClass } from './course-settings-styles';
	import SettingsSectionHeading from './SettingsSectionHeading.svelte';
	import { courseRefreshPhaseLabel } from './course-refresh-job';
	import type {
		TemplateCatalogStatus,
		VersionedCourseConfiguration
	} from './course-configuration-models';
	import {
		isValidTemplateExtension,
		parseExcludedPathSegmentsInput,
		parseTemplateExtensionsInput
	} from './course-configuration-validation';

	let {
		draft,
		highlightLanguageOptions,
		status,
		dirty,
		refreshing,
		refreshPhase,
		extensionsError,
		exclusionsError,
		onUpdate,
		onHighlightLanguagesChange,
		onRefresh
	}: {
		draft: VersionedCourseConfiguration;
		highlightLanguageOptions: { value: string; label: string }[];
		status: TemplateCatalogStatus | null;
		dirty: boolean;
		refreshing: boolean;
		refreshPhase: string | null;
		extensionsError: string;
		exclusionsError: string;
		onUpdate: (templates: VersionedCourseConfiguration['templates']) => void;
		onHighlightLanguagesChange: (languages: string[]) => void;
		onRefresh: () => void;
	} = $props();

	const automaticExtensions = $derived(draft.templates.automaticExtensions);

	function stateLabel(state: TemplateCatalogStatus['state']): string {
		switch (state) {
			case 'UNCONFIGURED':
				return m.settings_templates_state_unconfigured();
			case 'READY':
				return m.settings_templates_state_ready();
			case 'STALE':
				return m.settings_templates_state_stale();
			case 'ERROR':
				return m.settings_templates_state_error();
		}
	}

	function errorMessage(errorCode: string): string {
		switch (errorCode) {
			case 'FETCH_FAILED':
				return m.settings_templates_error_fetch();
			case 'COURSE_ID_MISMATCH':
				return m.settings_templates_error_course();
			case 'DUPLICATE_MODULE_NAME':
				return m.settings_templates_error_duplicate();
			case 'UNKNOWN_MODULE':
				return m.settings_templates_error_unknown_module();
			case 'INVALID_MODULE_DESCRIPTOR':
				return m.settings_templates_error_descriptor();
			case 'INVALID_URL':
				return m.settings_templates_error_url();
			case 'DOWNLOAD_FAILED':
				return m.settings_templates_error_download();
			default:
				return m.settings_templates_error_generic();
		}
	}

	function effectiveExtensions(): string[] {
		return parseTemplateExtensionsInput((status?.effectiveExtensions ?? []).join(','))
			.filter(isValidTemplateExtension)
			.slice(0, 64);
	}
</script>

<section class={courseSettingsSectionClass} aria-labelledby="settings-templates">
	<div class="flex flex-wrap items-start justify-between gap-3">
		<SettingsSectionHeading
			id="settings-templates"
			section="templates"
			title={m.settings_templates_title()}
			intro={m.settings_templates_intro()}
		/>
		<div class="flex flex-col items-start gap-1 sm:items-end">
			<button
				type="button"
				class="btn preset-tonal btn-sm"
				disabled={dirty || !draft.courseConfigUrl || refreshing}
				aria-describedby={dirty || !draft.courseConfigUrl
					? 'settings-template-refresh-hint'
					: undefined}
				onclick={onRefresh}
			>
				<RefreshCwIcon class={cn('size-4', refreshing && 'animate-spin')} />
				{m.settings_templates_refresh()}
			</button>
			<ActionHint
				id="settings-template-refresh-hint"
				message={dirty
					? m.settings_save_before_template_refresh()
					: m.settings_template_refresh_needs_url()}
				visible={dirty || !draft.courseConfigUrl}
			/>
			{#if refreshPhase}<span class="text-xs text-surface-500" role="status"
					>{courseRefreshPhaseLabel(refreshPhase)}</span
				>{/if}
		</div>
	</div>

	<div class="space-y-2">
		<MultiSelectCombobox
			id="settings-highlight-languages"
			label={m.settings_highlight_languages_label()}
			placeholder={m.settings_highlight_languages_add()}
			options={highlightLanguageOptions}
			value={draft.highlightLanguages}
			onValueChange={onHighlightLanguagesChange}
			noResultsLabel={m.settings_combobox_no_matches()}
			removeLabel={(option) => m.settings_remove_value({ value: option.label })}
		/>
		<p class="text-xs text-surface-600-400">{m.settings_highlight_languages_hint()}</p>
	</div>

	<div class="overflow-hidden rounded-2xl bg-surface-100-900">
		<SettingsToggleRow
			id="settings-template-extensions-automatic"
			label={m.settings_template_extensions_automatic()}
			hint={m.settings_template_extensions_automatic_hint()}
			checked={automaticExtensions}
			onCheckedChange={(checked) =>
				onUpdate({
					...draft.templates,
					automaticExtensions: checked,
					extensions: checked ? [] : effectiveExtensions()
				})}
		/>
	</div>

	{#if automaticExtensions}
		<div class="rounded-xl bg-surface-100-900 px-4 py-3">
			<p class="text-sm font-medium dark:text-surface-100">
				{m.settings_template_extensions_label()}
			</p>
			<p class="mt-1 text-sm text-surface-600-400">
				{(status?.effectiveExtensions ?? []).join(', ') || m.settings_templates_none_detected()}
			</p>
		</div>
	{:else}
		<FormField
			id="settings-template-extensions"
			label={m.settings_template_extensions_label()}
			error={extensionsError}
		>
			{#snippet children({ id, describedBy })}
				<input
					{id}
					class="input"
					value={draft.templates.extensions.join(', ')}
					oninput={(event) =>
						onUpdate({
							...draft.templates,
							extensions: parseTemplateExtensionsInput(event.currentTarget.value)
						})}
					aria-describedby={describedBy}
					aria-invalid={extensionsError ? 'true' : undefined}
				/>
			{/snippet}
		</FormField>
	{/if}

	<FormField
		id="settings-template-exclusions"
		label={m.settings_template_exclusions_label()}
		error={exclusionsError}
	>
		{#snippet children({ id, describedBy })}
			<input
				{id}
				class="input"
				value={draft.templates.excludedPathSegments.join(', ')}
				oninput={(event) =>
					onUpdate({
						...draft.templates,
						excludedPathSegments: parseExcludedPathSegmentsInput(event.currentTarget.value)
					})}
				aria-describedby={describedBy}
				aria-invalid={exclusionsError ? 'true' : undefined}
			/>
		{/snippet}
	</FormField>

	{#if status}
		<div class="rounded-xl border border-surface-300-700 p-3 text-sm dark:text-surface-200">
			<p class="font-medium">
				{m.settings_templates_status({ state: stateLabel(status.state) })}
			</p>
			<p class="mt-1 text-surface-600-400">
				{m.settings_templates_counts({
					discovered: status.discoveredModules,
					cached: status.cachedModules,
					failed: status.failedModules
				})}
			</p>
			{#if status.lastSuccessfulCheckAt}
				<p class="mt-1 text-surface-600-400">
					{m.settings_templates_last_checked({
						date: status.lastSuccessfulCheckAt,
						timeZone: APP_TIME_ZONE
					})}
				</p>
			{/if}
			{#if status.errorCode}
				<p class="mt-1 text-error-700-300">{errorMessage(status.errorCode)}</p>
			{/if}
		</div>
	{/if}
</section>
