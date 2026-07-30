<script lang="ts">
	import { goto } from '$app/navigation';
	import { page } from '$app/state';
	import NewCoursePage from '$lib/course/ui/NewCoursePage.svelte';

	let { data } = $props();
	const selectedCourseId = $derived.by(() => {
		const id = Number(page.url.searchParams.get('course'));
		return Number.isSafeInteger(id) && id > 0 ? id : null;
	});

	function selectCourse(courseId: number): void {
		const url = new URL(page.url);
		url.searchParams.set('course', String(courseId));
		void goto(`${url.pathname}${url.search}`, { keepFocus: true, noScroll: true });
	}
</script>

<NewCoursePage
	discovery={data.discovery}
	configuredCourses={data.configuredCourses}
	docsUrl={data.docsUrl}
	highlightLanguages={data.highlightLanguages}
	{selectedCourseId}
	onselect={selectCourse}
/>
