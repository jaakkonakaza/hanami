<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import AssignmentLink from './AssignmentLink.svelte';

	const { Story } = defineMeta({
		title: 'A+/Assignment link',
		component: AssignmentLink,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="States" asChild>
	<div class="grid max-w-96 gap-4 rounded-xl border border-surface-300-700 bg-surface-50-950 p-4">
		<AssignmentLink
			href="https://plus.cs.aalto.fi/"
			name="Programming assignment 3: Recursive parsers"
			points={8}
			maxPoints={10}
		/>
		<AssignmentLink
			href="https://plus.cs.aalto.fi/"
			name="Optional practice"
			points={0}
			maxPoints={0}
			showPoints={false}
		/>
	</div>
</Story>
