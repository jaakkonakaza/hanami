<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import AppDrawer from './AppDrawer.svelte';

	const { Story } = defineMeta({
		title: 'Components/App drawer',
		component: AppDrawer,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Left" asChild>
	<AppDrawer open title="Comment library">
		<div class="space-y-3 p-4">
			<p class="text-sm text-surface-700-300">
				Reusable feedback phrases stay available beside the review workspace.
			</p>
			<button type="button" class="btn w-full justify-start preset-tonal btn-sm">
				Correct and clearly explained
			</button>
			<button type="button" class="btn w-full justify-start preset-tonal btn-sm">
				Consider the edge case for an empty input
			</button>
		</div>
	</AppDrawer>
</Story>

<Story name="Bottom" asChild>
	<AppDrawer open placement="bottom" title="Comment library">
		<div class="space-y-2 p-4">
			<p class="text-sm font-medium">Mobile review tools</p>
			<p class="text-sm text-surface-700-300">A short bottom drawer keeps the code visible.</p>
		</div>
	</AppDrawer>
</Story>
