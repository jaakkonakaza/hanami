<script module>
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import CourseSettingsSkeleton from './CourseSettingsSkeleton.svelte';

	const { Story } = defineMeta({
		title: 'Course/Settings skeleton',
		component: CourseSettingsSkeleton,
		tags: ['autodocs']
	});
</script>

<Story name="Default" />
