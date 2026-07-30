<script lang="ts">
	import type { Course } from '$lib/course/model/course';
	import { EMPTY_USER_PREFERENCES } from '$lib/settings/preferences';
	import CourseLayout from './+layout.svelte';
	import CourseMountProbe from './CourseMountProbe.svelte';
	import type { LayoutData } from './$types';

	let { course }: { course: Course } = $props();
	const data = $derived({
		signin: false,
		me: null,
		isMac: false,
		docsUrl: 'https://docs.example',
		preferences: EMPTY_USER_PREFERENCES,
		viewport: 'wide',
		ltiError: null,
		ltiRequestId: undefined,
		course,
		aplusUrl: 'https://aplus.example',
		navbarBack: { href: `/${course.slug}`, label: course.name }
	} satisfies LayoutData);
</script>

<CourseLayout {data}>
	<CourseMountProbe courseId={course.id} />
</CourseLayout>
