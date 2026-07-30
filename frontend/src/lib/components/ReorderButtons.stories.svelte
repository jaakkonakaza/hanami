<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import ReorderButtons from './ReorderButtons.svelte';

	const { Story } = defineMeta({
		title: 'Components/Reorder buttons',
		component: ReorderButtons,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Positions" asChild>
	<div class="grid gap-3">
		{#each [{ label: 'First item', disableUp: true, disableDown: false }, { label: 'Middle item', disableUp: false, disableDown: false }, { label: 'Last item', disableUp: false, disableDown: true }] as item (item.label)}
			<div
				class="flex min-w-72 items-center justify-between gap-4 rounded-lg border border-surface-300-700 bg-surface-50-950 px-3 py-2"
			>
				<span class="text-sm">{item.label}</span>
				<ReorderButtons
					moveUpLabel={`Move ${item.label.toLowerCase()} up`}
					moveDownLabel={`Move ${item.label.toLowerCase()} down`}
					disableUp={item.disableUp}
					disableDown={item.disableDown}
					onmoveup={() => undefined}
					onmovedown={() => undefined}
				/>
			</div>
		{/each}
	</div>
</Story>
