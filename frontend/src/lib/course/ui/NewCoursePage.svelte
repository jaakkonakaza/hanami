<script lang="ts">
	import EmptyState from '$lib/components/EmptyState.svelte';
	import { m } from '$lib/paraglide/messages';
	import type { CourseConfigurationDiscovery } from '../course-configuration-models';
	import { newCourseDraftServices } from '../course-catalog-services';
	import type {
		ConfiguredCourseSource,
		NewCourseDraftServices
	} from '../model/new-course-draft-state.svelte';
	import { cn } from '$lib/utils/tailwind';

	let {
		discovery,
		configuredCourses,
		docsUrl = null,
		highlightLanguages = [],
		services = newCourseDraftServices,
		selectedCourseId = null,
		onselect
	}: {
		discovery: CourseConfigurationDiscovery[];
		configuredCourses: ConfiguredCourseSource[];
		docsUrl?: string | null;
		highlightLanguages?: string[];
		services?: NewCourseDraftServices;
		selectedCourseId?: number | null;
		onselect?: (courseId: number) => void;
	} = $props();
	const courses = $derived(discovery.filter((course) => !course.configured));
	let localSelectedCourseId = $state<number | null>(null);
	const activeSelectedCourseId = $derived(onselect ? selectedCourseId : localSelectedCourseId);
	const selectedCourse = $derived(
		courses.find((course) => course.id === activeSelectedCourseId) ?? null
	);
	let draftPageModule: Promise<typeof import('../NewCourseDraftPage.svelte')> | null = null;

	function selectCourse(courseId: number): void {
		if (onselect) {
			onselect(courseId);
			return;
		}
		localSelectedCourseId = courseId;
	}

	function loadDraftPage(): Promise<typeof import('../NewCourseDraftPage.svelte')> {
		return (draftPageModule ??= import('../NewCourseDraftPage.svelte'));
	}
</script>

<svelte:head><title>{m.settings_new_course_title()} · Hanami</title></svelte:head>

{#if selectedCourse}
	<main class="h-full min-h-0" data-testid="new-course-page">
		{#await loadDraftPage()}
			<div
				class="grid h-full min-h-0 place-items-center"
				role="status"
				aria-label={m.loading_page()}
				aria-busy="true"
			>
				<div
					class="size-6 animate-spin rounded-full border-2 border-surface-300-700 border-t-primary-500"
					aria-hidden="true"
				></div>
			</div>
		{:then { default: NewCourseDraftPage }}
			{#key selectedCourse.id}
				<NewCourseDraftPage
					course={selectedCourse}
					sources={configuredCourses}
					{docsUrl}
					{highlightLanguages}
					{services}
				/>
			{/key}
		{/await}
	</main>
{:else}
	<main class="mx-auto w-full max-w-4xl space-y-6 p-6 md:p-10">
		<header>
			<h2 class="text-2xl font-semibold">{m.settings_new_course_title()}</h2>
			<p class="mt-1 text-sm text-surface-700-300">{m.settings_add_course_intro()}</p>
		</header>
		{#if courses.length > 0}
			<section class="space-y-3" aria-labelledby="new-course-available-courses">
				<h3 id="new-course-available-courses" class="text-lg font-semibold">
					{m.home_courses_title()}
				</h3>
				<ul class="grid gap-3 sm:grid-cols-2">
					{#each courses as course (course.id)}
						<li>
							<button
								type="button"
								class={cn(
									'w-full rounded-xl border border-surface-300-700 p-4 text-left transition-colors',
									'hover:border-primary-400-600 hover:bg-primary-50-950'
								)}
								onclick={() => selectCourse(course.id)}
							>
								<span class="block font-medium">{course.name}</span>
								{#if course.code}
									<span class="mt-1 block text-sm text-surface-600-400">{course.code}</span>
								{/if}
							</button>
						</li>
					{/each}
				</ul>
			</section>
		{:else}
			<EmptyState title={m.home_no_courses_title()} body={m.settings_new_course_intro()} />
		{/if}
	</main>
{/if}
