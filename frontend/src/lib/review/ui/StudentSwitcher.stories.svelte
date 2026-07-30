<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import StudentSwitcherStoryHarness from './StudentSwitcherStoryHarness.svelte';

	const { Story } = defineMeta({
		title: 'Review/Student switcher',
		component: StudentSwitcherStoryHarness,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Filtered student list" />
