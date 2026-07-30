<script lang="ts">
	import CodeEditorToggleButton from '$lib/components/CodeEditorToggleButton.svelte';
	import ConfigurationEditorPanel from '$lib/components/ConfigurationEditorPanel.svelte';
	import {
		diagnosticAtJsonPath,
		parseJsonDocument
	} from '$lib/components/configuration-diagnostics';
	import {
		JSON_CONFIGURATION_FORMAT,
		type ConfigurationValidation
	} from '$lib/components/configuration-editor';
	import ConfigurationWorkspace from '$lib/workspace/ConfigurationWorkspace.svelte';
	import CourseSettingsFormatTabs from './CourseSettingsFormatTabs.svelte';
	import CourseSettingsSectionsStoryHarness from './CourseSettingsSectionsStoryHarness.svelte';
	import { editableCourseConfigurationCompletionSchema } from './editable-course-configuration-completions';

	type StorySettings = {
		name: string;
		languages: string[];
		highlightLanguages: string[];
		courseConfigUrl: string | null;
		templates: {
			automaticExtensions: boolean;
			extensions: string[];
			excludedPathSegments: string[];
		};
		visibleTagSlugs: string[];
		listed: boolean;
	};

	let settings = $state<StorySettings>({
		name: 'Programming 1',
		languages: ['en', 'fi'],
		highlightLanguages: ['java', 'python'],
		courseConfigUrl: 'https://plus.example.test/course/config.yaml',
		templates: {
			automaticExtensions: true,
			extensions: [],
			excludedPathSegments: ['node_modules', 'build']
		},
		visibleTagSlugs: ['english', 'needs-support'],
		listed: true
	});
	const generatedSource = $derived(`${JSON.stringify(settings, null, 2)}\n`);
	const completionSchema = editableCourseConfigurationCompletionSchema(
		{
			name: 'Programming 1',
			languages: ['en', 'fi'],
			highlightLanguages: ['java', 'python'],
			courseConfigUrl: 'https://plus.example.test/course/config.yaml',
			templates: {
				automaticExtensions: true,
				extensions: [],
				excludedPathSegments: ['node_modules', 'build']
			},
			listed: true,
			visibleTagSlugs: ['english', 'needs-support'],
			schemaVersion: 1,
			id: 1,
			slug: 'programming-1',
			ltiLoginUrl: null,
			tags: [
				{
					slug: 'english',
					name: 'English',
					description: '',
					color: '',
					fontWhite: false
				},
				{
					slug: 'needs-support',
					name: 'Needs support',
					description: '',
					color: '',
					fontWhite: false
				}
			],
			graders: [],
			manualGradingExercises: [],
			revision: 1
		},
		['java', 'python']
	);
	const messages = {
		valid: 'Configuration is valid',
		validating: 'Checking…',
		unsaved: 'Unsaved changes',
		upload: 'Import file',
		download: 'Export file',
		save: 'Replace',
		saveFailed: 'Saving failed'
	};

	function validate(source: string): ConfigurationValidation<StorySettings> {
		const document = parseJsonDocument(source);
		if (!document.valid) {
			return {
				valid: false,
				error: 'Invalid JSON',
				diagnostics: document.diagnostics
			};
		}
		const value = document.value as Partial<StorySettings>;
		if (typeof value.name !== 'string') {
			return {
				valid: false,
				error: 'name must be a string',
				diagnostics: [diagnosticAtJsonPath(source, document.root, ['name'], 'Enter a course name.')]
			};
		}
		return {
			valid: true,
			value: {
				name: value.name,
				languages: Array.isArray(value.languages) ? value.languages.map(String) : [],
				highlightLanguages: Array.isArray(value.highlightLanguages)
					? value.highlightLanguages.map(String)
					: [],
				courseConfigUrl: typeof value.courseConfigUrl === 'string' ? value.courseConfigUrl : null,
				templates:
					typeof value.templates === 'object' && value.templates !== null
						? (value.templates as StorySettings['templates'])
						: {
								automaticExtensions: true,
								extensions: [],
								excludedPathSegments: []
							},
				visibleTagSlugs: Array.isArray(value.visibleTagSlugs)
					? value.visibleTagSlugs.map(String)
					: [],
				listed: value.listed === true
			}
		};
	}
</script>

{#snippet settingsPanel()}
	<CourseSettingsSectionsStoryHarness />
{/snippet}

{#snippet editorPanel()}
	<div class="flex h-full min-h-0 flex-col">
		<header class="flex min-h-14 shrink-0 items-stretch gap-3 border-b border-surface-200-800 px-4">
			<CourseSettingsFormatTabs active="json" onJson={() => undefined} onCsv={() => undefined} />
			<div class="ml-auto self-center">
				<CodeEditorToggleButton
					open
					label="Code editor"
					closeLabel="Close"
					onclick={() => undefined}
				/>
			</div>
		</header>
		<div class="min-h-0 flex-1">
			<ConfigurationEditorPanel
				title="All course settings"
				{generatedSource}
				modelFingerprint={JSON.stringify(settings)}
				format={JSON_CONFIGURATION_FORMAT}
				filename="programming-1-settings.json"
				{messages}
				{validate}
				{completionSchema}
				onvalidchange={(value) => (settings = value)}
				onclose={() => undefined}
				showHeader={false}
				showRestore={false}
				editorCanShrink
			/>
		</div>
	</div>
{/snippet}

<div class="flex h-dvh min-h-0 flex-col">
	<ConfigurationWorkspace
		form={settingsPanel}
		editor={editorPanel}
		formLabel="Course settings"
		editorLabel="Code editor"
		formId="storybook-settings"
		editorId="storybook-code"
	/>
</div>
