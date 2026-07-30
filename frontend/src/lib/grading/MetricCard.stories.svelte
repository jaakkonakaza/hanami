<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import MetricCard from './MetricCard.svelte';

	const { Story } = defineMeta({
		title: 'Grading/Metric card',
		component: MetricCard,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Tones" asChild>
	<div class="grid w-[42rem] max-w-[90vw] grid-cols-3 gap-3">
		<MetricCard label="Assigned" value={28} />
		<MetricCard label="Ready" value={12} tone="primary" />
		<MetricCard label="Sent" value={164} tone="success" />
	</div>
</Story>
