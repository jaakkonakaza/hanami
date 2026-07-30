<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import FeedbackCommentCard from './FeedbackCommentCard.svelte';

	const { Story } = defineMeta({
		title: 'Feedback/Comment card',
		component: FeedbackCommentCard,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Formatted comment" asChild>
	<div class="w-[42rem] max-w-[90vw]">
		<FeedbackCommentCard
			id="architecture"
			content="<p><strong>Clear structure.</strong> The parser stages are easy to follow.</p><ul><li>Tokenization is isolated.</li><li>Error messages include useful context.</li></ul>"
		/>
	</div>
</Story>
