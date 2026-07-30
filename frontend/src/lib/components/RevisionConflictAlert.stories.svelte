<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import RevisionConflictAlert from './RevisionConflictAlert.svelte';

	const { Story } = defineMeta({
		title: 'Components/Revision conflict alert',
		component: RevisionConflictAlert,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Default" asChild>
	<div class="w-[42rem] max-w-[90vw]">
		<RevisionConflictAlert onreload={() => undefined} />
	</div>
</Story>
