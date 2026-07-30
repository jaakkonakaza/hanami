<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import AppTooltip from './AppTooltip.svelte';

	const { Story } = defineMeta({
		title: 'Components/App tooltip',
		component: AppTooltip,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Plain text" asChild>
	<AppTooltip text="Save changes" openDelay={0}>
		{#snippet trigger(attributes)}
			<button {...attributes} type="button" class="btn preset-tonal">Hover or focus me</button>
		{/snippet}
	</AppTooltip>
</Story>

<Story name="Rich content" asChild>
	<AppTooltip placement="right" openDelay={0} contentClass="w-64 p-3">
		{#snippet trigger(attributes)}
			<button {...attributes} type="button" class="btn preset-tonal">Submission details</button>
		{/snippet}
		{#snippet content()}
			<div class="space-y-1">
				<p class="font-medium">Ready to send</p>
				<p class="text-surface-600-400">All rubric categories have been completed.</p>
			</div>
		{/snippet}
	</AppTooltip>
</Story>
