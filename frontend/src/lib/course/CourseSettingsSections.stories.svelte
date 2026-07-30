<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import CourseSettingsSectionsStoryHarness from './CourseSettingsSectionsStoryHarness.svelte';
	import CourseSettingsSplitStoryHarness from './CourseSettingsSplitStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Course/Settings sections',
		component: CourseSettingsSectionsStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Configured course" />
<Story name="Split JSON editor" asChild>
	<CourseSettingsSplitStoryHarness />
</Story>
