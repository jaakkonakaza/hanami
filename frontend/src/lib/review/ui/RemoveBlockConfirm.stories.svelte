<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import RemoveBlockConfirm from './RemoveBlockConfirm.svelte';

	const { Story } = defineMeta({
		title: 'Review/Remove block confirmation',
		component: RemoveBlockConfirm,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="File with comments" asChild>
	<RemoveBlockConfirm
		title="Remove hello.py?"
		body="This file has 3 comments. Choose whether to keep them for another submission version."
		onKeepComments={() => undefined}
		onDeleteComments={() => undefined}
		onCancel={() => undefined}
	/>
</Story>
