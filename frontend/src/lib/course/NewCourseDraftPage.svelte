<script lang="ts">
	import CodeXmlIcon from '@lucide/svelte/icons/code-xml';
	import { goto, invalidate } from '$app/navigation';
	import { resolve } from '$app/paths';
	import { onMount, tick, untrack } from 'svelte';
	import Alert from '$lib/components/Alert.svelte';
	import type { NewCourseNavbarLiveController } from '$lib/navbar/workspace-navbar';
	import { useWorkspaceNavbarController } from '$lib/navbar/workspace-navbar-context.svelte';
	import { courseCatalogLoadKey } from '$lib/navigation/load-keys';
	import { m } from '$lib/paraglide/messages';
	import { getOptionalToastState } from '$lib/stores/toast.svelte';
	import {
		configurationEditorEntrance,
		waitForConfigurationEditorExit
	} from '$lib/workspace/configuration-workspace';
	import ConfigurationWorkspace from '$lib/workspace/ConfigurationWorkspace.svelte';
	import ToolRailButton from '$lib/workspace/ToolRailButton.svelte';
	import { getViewport } from '$lib/workspace/viewport.svelte';
	import CourseIntegrationFields from './IntegrationFields.svelte';
	import CourseSettingsNav from './CourseSettingsNav.svelte';
	import SettingsSectionHeading from './SettingsSectionHeading.svelte';
	import type { CourseConfigurationDiscovery } from './course-configuration-models';
	import {
		NewCourseDraftState,
		type ConfiguredCourseSource,
		type NewCourseDraftError,
		type NewCourseDraftServices
	} from './model/new-course-draft-state.svelte';
	import { courseSettingsScrollSpy } from './course-settings-scroll-spy';
	import { NEW_COURSE_SECTION_IDS } from './course-settings-sections';
	import NewCourseCopyFields from './ui/NewCourseCopyFields.svelte';
	import NewCourseDetailsFields from './ui/NewCourseDetailsFields.svelte';
	import NewCourseGraderFields from './ui/NewCourseGraderFields.svelte';
	import NewCourseTagFields from './ui/NewCourseTagFields.svelte';

	let {
		course,
		sources,
		docsUrl = null,
		highlightLanguages,
		services
	}: {
		course: CourseConfigurationDiscovery;
		sources: ConfiguredCourseSource[];
		docsUrl?: string | null;
		highlightLanguages: string[];
		services: NewCourseDraftServices;
	} = $props();
	let workspaceOpen = $state(false);
	const draft = new NewCourseDraftState(
		untrack(() => course),
		untrack(() => sources),
		untrack(() => services),
		(count) => confirm(m.settings_tag_claims_remove_confirm({ count }))
	);
	const courseConfigUrlError = $derived(
		draft.courseConfigUrlInvalid ? m.settings_course_config_url_invalid() : ''
	);
	const operationErrorTitle = $derived(errorTitle(draft.operationError));
	const toast = getOptionalToastState();
	const viewport = getViewport();
	let mounted = false;
	let configurationEditorVisible = $state(false);
	let configurationTrigger = $state<HTMLButtonElement | null>(null);
	let ConfigurationEditor = $state<
		typeof import('./NewCourseConfigurationEditor.svelte').default | null
	>(null);
	let configurationEditor = $state<{ flush: () => Promise<boolean> } | null>(null);
	let configurationLoad = $state<Promise<void> | null>(null);
	let configurationClosing = false;
	let activeSectionId = $state<(typeof NEW_COURSE_SECTION_IDS)[number]>('new-course-general');
	let scrollingToSectionId = $state<string | null>(null);

	const navbarController: NewCourseNavbarLiveController = {
		kind: 'new-course',
		selected: true,
		get draftName() {
			return draft.name.trim() || course.name;
		},
		get saving() {
			return draft.saving;
		},
		get formValid() {
			return draft.formValid;
		},
		get disabled() {
			return draft.formDisabled;
		},
		get codeEditorOpen() {
			return workspaceOpen;
		},
		createCourse: () => create(),
		openCodeEditor: (trigger) => void openConfiguration(trigger),
		closeCodeEditor: () => void closeConfiguration()
	};
	useWorkspaceNavbarController(navbarController);

	onMount(() => {
		mounted = true;
		void draft.loadTargetContext();
		return () => {
			mounted = false;
		};
	});

	function ensureConfigurationEditor(): Promise<void> {
		if (ConfigurationEditor) return Promise.resolve();
		configurationLoad ??= import('./NewCourseConfigurationEditor.svelte')
			.then(({ default: editor }) => {
				if (!mounted) return;
				ConfigurationEditor = editor;
			})
			.finally(() => {
				configurationLoad = null;
			});
		return configurationLoad;
	}

	async function openConfiguration(trigger: HTMLButtonElement): Promise<void> {
		configurationTrigger = trigger;
		try {
			await ensureConfigurationEditor();
			if (!mounted || !ConfigurationEditor) return;
			workspaceOpen = true;
			await tick();
			configurationEditorVisible = true;
			await tick();
			document
				.querySelector<HTMLButtonElement>('#new-course-code-editor-close')
				?.focus({ preventScroll: true });
		} catch {
			configurationEditorVisible = false;
			workspaceOpen = false;
			if (configurationTrigger?.isConnected) configurationTrigger.focus();
			configurationTrigger = null;
			toast?.error(m.toast_save_failed_title(), m.toast_save_failed_body());
		}
	}

	async function closeConfiguration(): Promise<void> {
		if (!configurationEditorVisible || configurationClosing) return;
		configurationClosing = true;
		try {
			if (configurationEditor && !(await configurationEditor.flush())) return;
			configurationEditorVisible = false;
			await tick();
			await waitForConfigurationEditorExit();
			workspaceOpen = false;
			configurationEditor = null;
			await tick();
			if (configurationTrigger?.isConnected) {
				configurationTrigger.focus();
			} else {
				document.querySelector<HTMLButtonElement>('#new-course-code-editor-toggle')?.focus();
			}
			configurationTrigger = null;
		} finally {
			configurationClosing = false;
		}
	}

	async function create(): Promise<void> {
		if (draft.formDisabled) return;
		if (configurationEditor && !(await configurationEditor.flush())) return;
		const result = await draft.create();
		if (!result.ok) return;
		await invalidate(courseCatalogLoadKey);
		await goto(resolve(`/${result.slug}/settings`));
	}

	function selectSection(id: string): void {
		if (!NEW_COURSE_SECTION_IDS.includes(id as (typeof NEW_COURSE_SECTION_IDS)[number])) return;
		activeSectionId = id as (typeof NEW_COURSE_SECTION_IDS)[number];
		scrollingToSectionId = id;
	}

	function errorTitle(error: NewCourseDraftError | null): string {
		switch (error?.kind) {
			case 'target-load':
				return m.settings_new_course_target_load_failed();
			case 'copy-load':
				return m.settings_new_course_copy_failed();
			case 'grader-add':
				return m.settings_graders_add_failed();
			case 'invalid':
				return m.settings_new_course_invalid();
			case 'create':
				return m.toast_save_failed_title();
			default:
				return '';
		}
	}
</script>

{#snippet courseForm()}
	<div class="@container/settings-form w-full">
		<div
			class="mx-auto grid w-full max-w-6xl gap-6 px-4 pb-6 transition-[grid-template-columns] duration-200 ease-out motion-reduce:transition-none md:grid-cols-[3.5rem_minmax(0,1fr)] md:px-8 md:pb-10 @5xl/settings-form:grid-cols-[12rem_minmax(0,1fr)]"
		>
			<CourseSettingsNav variant="new-course" {activeSectionId} onselect={selectSection} />
			<div
				class="min-w-0 space-y-6 pt-3"
				use:courseSettingsScrollSpy={{
					sectionIds: NEW_COURSE_SECTION_IDS,
					lockedId: scrollingToSectionId,
					onactive: (id) => {
						activeSectionId = id as (typeof NEW_COURSE_SECTION_IDS)[number];
					},
					onsettled: () => {
						scrollingToSectionId = null;
					}
				}}
			>
				<header>
					<h2 class="text-2xl font-semibold">{m.settings_new_course_title()}</h2>
					<p class="mt-1 text-sm text-surface-700-300">
						{m.settings_new_course_draft_intro()}
					</p>
				</header>

				{#if draft.operationError}
					<Alert tone="error">
						<div class="font-medium">{operationErrorTitle}</div>
						{#if draft.operationError.detail}
							<div class="mt-1">{draft.operationError.detail}</div>
						{/if}
					</Alert>
				{/if}

				<section
					class="space-y-5 rounded-xl border border-surface-300-700 p-5"
					aria-labelledby="new-course-general"
				>
					<SettingsSectionHeading
						id="new-course-general"
						section="general"
						title={m.settings_general_title()}
						compact
					/>
					<NewCourseCopyFields state={draft} {sources} />
					<NewCourseDetailsFields state={draft} />
				</section>

				<div class="rounded-xl border border-surface-300-700 p-5">
					<NewCourseTagFields state={draft} />
				</div>

				<div class="rounded-xl border border-surface-300-700 p-5">
					<NewCourseGraderFields state={draft} />
				</div>

				<section
					class="space-y-3 rounded-xl border border-surface-300-700 p-5"
					aria-labelledby="new-course-integration"
				>
					<SettingsSectionHeading
						id="new-course-integration"
						section="integration"
						title={m.settings_integration_title()}
						compact
					/>
					<CourseIntegrationFields
						idPrefix="new-course"
						courseConfigUrl={draft.courseConfigUrl}
						{courseConfigUrlError}
						ltiLoginUrl={draft.ltiLoginUrl}
						{docsUrl}
						loading={draft.loadingTarget}
						disabled={draft.formDisabled}
						onCourseConfigUrlChange={(value) => (draft.courseConfigUrl = value)}
					/>
				</section>
			</div>
		</div>
	</div>
{/snippet}

{#snippet configurationEditorPanel()}
	<div class="h-full min-h-0" transition:configurationEditorEntrance={viewport.wide}>
		{#if ConfigurationEditor}
			<ConfigurationEditor
				bind:this={configurationEditor}
				state={draft}
				{highlightLanguages}
				onclose={closeConfiguration}
			/>
		{/if}
	</div>
{/snippet}

{#snippet codeEditorTools()}
	<ToolRailButton
		id="new-course-code-editor-toggle"
		icon={CodeXmlIcon}
		label={workspaceOpen ? m.dialog_close() : m.settings_code_editor()}
		pressed={workspaceOpen}
		onclick={(event) => {
			if (workspaceOpen) void closeConfiguration();
			else void openConfiguration(event.currentTarget as HTMLButtonElement);
		}}
	/>
{/snippet}

{#if workspaceOpen && !viewport.wide}
	<div class="h-full min-h-0 overflow-hidden">
		{#if configurationEditorVisible}
			{@render configurationEditorPanel()}
		{/if}
	</div>
{:else}
	<ConfigurationWorkspace
		form={courseForm}
		editor={configurationEditorPanel}
		formLabel={m.settings_new_course_title()}
		editorLabel={m.settings_code_editor()}
		editorVisible={workspaceOpen && configurationEditorVisible}
		formId="new-course-form-panel"
		editorId="new-course-code-panel"
		tools={codeEditorTools}
		toolsLabel={m.settings_code_editor()}
	/>
{/if}
