<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import TreeSkeleton from './TreeSkeleton.svelte';

	const { Story } = defineMeta({
		title: 'Files/Tree skeleton',
		component: TreeSkeleton,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Default" asChild>
	<div class="h-[28rem] w-80 max-w-[90vw] overflow-hidden rounded-xl border border-surface-300-700">
		<TreeSkeleton rows={16} />
	</div>
</Story>
