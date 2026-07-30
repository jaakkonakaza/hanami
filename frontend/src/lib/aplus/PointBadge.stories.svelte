<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import PointBadge from './PointBadge.svelte';

	const { Story } = defineMeta({
		title: 'A+/Point badge',
		component: PointBadge,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="States" asChild>
	<div class="flex items-center gap-4">
		<PointBadge points={0} maxPoints={10} />
		<PointBadge points={6} maxPoints={10} />
		<PointBadge points={10} maxPoints={10} />
		<PointBadge points={0} maxPoints={10} loaded={false} />
	</div>
</Story>
