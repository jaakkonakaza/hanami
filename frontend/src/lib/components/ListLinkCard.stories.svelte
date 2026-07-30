<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import BookOpenIcon from '@lucide/svelte/icons/book-open';
	import ListLinkCard from './ListLinkCard.svelte';

	const { Story } = defineMeta({
		title: 'Components/List link card',
		component: ListLinkCard,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Default" asChild>
	<div class="w-[32rem] max-w-[90vw]">
		<ListLinkCard
			href="/courses/programming-1"
			icon={BookOpenIcon}
			title="Programming 1"
			subtitle="CS-A1110 · Spring 2026"
		/>
	</div>
</Story>
