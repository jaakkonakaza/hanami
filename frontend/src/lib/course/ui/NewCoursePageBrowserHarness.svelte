<script lang="ts">
	import WorkspaceNavbarPresenter from '$lib/navbar/WorkspaceNavbarPresenter.svelte';
	import { provideWorkspaceNavbarTarget } from '$lib/navbar/workspace-navbar-context.svelte';
	import type { WorkspaceNavbarViewModel } from '$lib/navbar/workspace-navbar';
	import type { CourseConfigurationDiscovery } from '../course-configuration-models';
	import type {
		ConfiguredCourseSource,
		NewCourseDraftServices
	} from '../model/new-course-draft-state.svelte';
	import NewCoursePage from './NewCoursePage.svelte';

	let {
		discovery,
		configuredCourses,
		docsUrl = null,
		highlightLanguages = [],
		services
	}: {
		discovery: CourseConfigurationDiscovery[];
		configuredCourses: ConfiguredCourseSource[];
		docsUrl?: string | null;
		highlightLanguages?: string[];
		services: NewCourseDraftServices;
	} = $props();

	provideWorkspaceNavbarTarget();
	const navbar: Extract<WorkspaceNavbarViewModel, { kind: 'new-course' }> = {
		kind: 'new-course',
		selected: false,
		draftName: '',
		saving: false,
		formValid: false,
		disabled: true,
		codeEditorOpen: false
	};
</script>

<nav class="flex h-14 items-center">
	<WorkspaceNavbarPresenter data={navbar} part="actions" />
	<span class="grow"></span>
	<WorkspaceNavbarPresenter data={navbar} part="tools" />
</nav>
<NewCoursePage {discovery} {configuredCourses} {docsUrl} {highlightLanguages} {services} />
