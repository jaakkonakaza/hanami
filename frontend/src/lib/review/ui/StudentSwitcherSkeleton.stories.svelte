<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import StudentSwitcherSkeleton from './StudentSwitcherSkeleton.svelte';

	const { Story } = defineMeta({
		title: 'Review/Student switcher skeleton',
		component: StudentSwitcherSkeleton,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Loading roster" args={{ onclose: () => undefined }} />
