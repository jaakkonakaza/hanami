<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import CommentBlockLabel from './CommentBlockLabel.svelte';

	const { Story } = defineMeta({
		title: 'Annotations/Comment block label',
		component: CommentBlockLabel,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="States" asChild>
	<div class="grid gap-4">
		<CommentBlockLabel />
		<CommentBlockLabel>
			{#snippet trailing()}
				<span class="rounded-full bg-surface-200-800 px-1.5 py-0.5 text-[10px]">Staff only</span>
			{/snippet}
		</CommentBlockLabel>
	</div>
</Story>
