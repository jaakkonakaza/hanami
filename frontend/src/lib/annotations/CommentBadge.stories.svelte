<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import CommentBadge from './CommentBadge.svelte';

	const { Story } = defineMeta({
		title: 'Annotations/Comment badge',
		component: CommentBadge,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Counts" asChild>
	<div class="flex items-center gap-3">
		<CommentBadge count={1} />
		<CommentBadge count={8} />
		<CommentBadge count={128} />
	</div>
</Story>
