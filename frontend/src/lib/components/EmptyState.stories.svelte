<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import EmptyState from './EmptyState.svelte';

	const { Story } = defineMeta({
		title: 'Components/Empty state',
		component: EmptyState,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="States" asChild>
	<div class="grid w-[36rem] max-w-[90vw] gap-4">
		<EmptyState title="No submissions" body="Submissions will appear here after students submit." />
		<EmptyState body="No results match the current filters." />
		<EmptyState title="Nothing selected" bordered={false} />
	</div>
</Story>
