<script lang="ts">
	import CourseDeletionSettings from './CourseDeletionSettings.svelte';
	import CourseDetailsSettings from './CourseDetailsSettings.svelte';
	import CourseGraderSettings from './CourseGraderSettings.svelte';
	import CourseIntegrationSettings from './CourseIntegrationSettings.svelte';
	import CourseSettingsNav from './CourseSettingsNav.svelte';
	import CourseTagSettings from './CourseTagSettings.svelte';
	import CourseTemplateSettings from './CourseTemplateSettings.svelte';
	import { courseSettingsScrollSpy } from './course-settings-scroll-spy';
	import { COURSE_SETTINGS_SECTION_IDS } from './course-settings-sections';
	import type {
		ConfiguredGraderView,
		VersionedCourseConfiguration
	} from './course-configuration-models';

	let draft = $state<VersionedCourseConfiguration>({
		revision: 1,
		schemaVersion: 1,
		id: 7,
		slug: 'programming-1',
		name: 'Programming 1',
		languages: ['en', 'fi'],
		highlightLanguages: ['java', 'python'],
		courseConfigUrl: 'https://plus.example.test/course/config.yaml',
		templates: {
			automaticExtensions: true,
			extensions: [],
			excludedPathSegments: ['node_modules', 'build']
		},
		ltiLoginUrl: 'https://plus.example.test/lti-login',
		listed: true,
		tags: [
			{
				slug: 'english',
				name: 'English',
				description: 'English-language submissions',
				color: '#dbeafe',
				fontWhite: false
			},
			{
				slug: 'needs-support',
				name: 'Needs support',
				description: 'Students who requested additional support',
				color: '#fef3c7',
				fontWhite: false
			}
		],
		visibleTagSlugs: ['english', 'needs-support'],
		graders: [
			{
				userId: 12,
				languages: ['en'],
				feedbackTags: ['needs-support'],
				gradingTags: ['english']
			}
		],
		manualGradingExercises: []
	});
	let staff = $state<ConfiguredGraderView[]>([
		{
			userId: 12,
			username: 'ada',
			fullName: 'Ada Lovelace',
			role: 'TEACHER',
			languages: ['en'],
			feedbackTags: ['needs-support'],
			gradingTags: ['english']
		}
	]);
	let activeSectionId = $state<(typeof COURSE_SETTINGS_SECTION_IDS)[number]>('settings-general');
	let scrollingToSectionId = $state<string | null>(null);
</script>

<div class="@container/settings-form h-dvh overflow-y-auto">
	<div
		class="mx-auto grid w-full max-w-6xl gap-6 px-4 pb-6 transition-[grid-template-columns] duration-200 ease-out motion-reduce:transition-none md:grid-cols-[3.5rem_minmax(0,1fr)] md:px-8 md:pb-10 @5xl/settings-form:grid-cols-[12rem_minmax(0,1fr)]"
	>
		<CourseSettingsNav
			{activeSectionId}
			onselect={(id) => {
				activeSectionId = id as (typeof COURSE_SETTINGS_SECTION_IDS)[number];
				scrollingToSectionId = id;
			}}
		/>
		<div
			class="min-w-0 space-y-6 pt-3"
			use:courseSettingsScrollSpy={{
				sectionIds: COURSE_SETTINGS_SECTION_IDS,
				lockedId: scrollingToSectionId,
				onactive: (id) => {
					activeSectionId = id as (typeof COURSE_SETTINGS_SECTION_IDS)[number];
				},
				onsettled: () => {
					scrollingToSectionId = null;
				}
			}}
		>
			<CourseDetailsSettings
				{draft}
				nameError=""
				onUpdate={(patch) => (draft = { ...draft, ...patch })}
				onLanguagesChange={(languages) => (draft = { ...draft, languages })}
			/>
			<CourseTemplateSettings
				{draft}
				highlightLanguageOptions={[
					{ value: 'java', label: 'Java' },
					{ value: 'python', label: 'Python' },
					{ value: 'typescript', label: 'TypeScript' }
				]}
				status={{
					source: draft.courseConfigUrl,
					state: 'READY',
					discoveredModules: 14,
					cachedModules: 14,
					failedModules: 0,
					lastSuccessfulCheckAt: 1_753_611_200_000,
					errorCode: null,
					effectiveExtensions: ['java', 'py']
				}}
				dirty={false}
				refreshing={false}
				refreshPhase={null}
				extensionsError=""
				exclusionsError=""
				onUpdate={(templates) => (draft = { ...draft, templates })}
				onHighlightLanguagesChange={(highlightLanguages) =>
					(draft = { ...draft, highlightLanguages })}
				onRefresh={() => undefined}
			/>
			<CourseTagSettings
				{draft}
				dirty={false}
				refreshing={false}
				refreshPhase={null}
				onVisibleTagsChange={(visibleTagSlugs) => {
					draft = { ...draft, visibleTagSlugs };
					return true;
				}}
				onRefresh={() => undefined}
			/>
			<CourseGraderSettings
				{draft}
				{staff}
				adding={false}
				onAddByEmail={async () => true}
				onRemove={(userId) => {
					staff = staff.filter((member) => member.userId !== userId);
					draft = { ...draft, graders: draft.graders.filter((grader) => grader.userId !== userId) };
				}}
				onUpdate={(userId, patch) =>
					(draft = {
						...draft,
						graders: draft.graders.map((grader) =>
							grader.userId === userId ? { ...grader, ...patch } : grader
						)
					})}
			/>
			<CourseIntegrationSettings
				courseConfigUrl={draft.courseConfigUrl}
				courseConfigUrlError=""
				ltiLoginUrl={draft.ltiLoginUrl}
				docsUrl="https://example.test/docs"
				onCourseConfigUrlChange={(courseConfigUrl) => (draft = { ...draft, courseConfigUrl })}
			/>
			<CourseDeletionSettings
				courseName={draft.name}
				busy={false}
				disabled={false}
				onDelete={async () => undefined}
			/>
		</div>
	</div>
</div>
