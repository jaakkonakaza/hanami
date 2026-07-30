<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import StatusPill from './StatusPill.svelte';

	const statuses = ['DRAFT', 'READY', 'SENT'] as const;
	const variants = ['queue', 'switcher', 'overview', 'submissions', 'workspace'] as const;

	const { Story } = defineMeta({
		title: 'Grading/Status pill',
		component: StatusPill,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Variants" asChild>
	<div class="grid grid-cols-[auto_repeat(3,minmax(4rem,auto))] items-center gap-3">
		<span></span>
		{#each statuses as status (status)}
			<strong class="text-xs text-surface-600-400">{status}</strong>
		{/each}
		{#each variants as variant (variant)}
			<span class="text-xs text-surface-600-400">{variant}</span>
			{#each statuses as status (status)}
				<StatusPill {status} {variant} />
			{/each}
		{/each}
	</div>
</Story>
