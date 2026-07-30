<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import SkeletonBar from './SkeletonBar.svelte';

	const { Story } = defineMeta({
		title: 'Components/Skeleton bar',
		component: SkeletonBar,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Shapes" asChild>
	<div class="grid w-[32rem] max-w-[90vw] gap-4" role="status" aria-label="Loading placeholders">
		<SkeletonBar class="h-8 w-2/3 rounded-lg" />
		<SkeletonBar class="h-4 w-full animate-pulse rounded" />
		<SkeletonBar class="h-4 w-4/5 animate-pulse rounded" />
		<div class="flex gap-3">
			<SkeletonBar class="size-10 rounded-full" />
			<SkeletonBar tone="primary" class="h-10 grow rounded-xl" />
		</div>
	</div>
</Story>
