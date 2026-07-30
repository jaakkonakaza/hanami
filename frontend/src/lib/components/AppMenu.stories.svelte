<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import CopyIcon from '@lucide/svelte/icons/copy';
	import MoreVerticalIcon from '@lucide/svelte/icons/ellipsis-vertical';
	import PencilIcon from '@lucide/svelte/icons/pencil';
	import Trash2Icon from '@lucide/svelte/icons/trash-2';
	import AppMenu from './AppMenu.svelte';
	import AppMenuItem from './AppMenuItem.svelte';

	const { Story } = defineMeta({
		title: 'Components/App menu',
		component: AppMenu,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Open" asChild>
	<div class="flex h-64 w-72 items-start justify-center pt-8">
		<AppMenu
			open
			triggerTitle="File actions"
			triggerClass="touch-target btn preset-tonal btn-sm"
			contentClass="min-w-44"
		>
			{#snippet trigger()}
				<MoreVerticalIcon class="size-4" aria-hidden="true" />
				File actions
			{/snippet}
			<AppMenuItem onclick={() => undefined} class="flex items-center gap-2">
				<PencilIcon class="size-4" aria-hidden="true" />Rename
			</AppMenuItem>
			<AppMenuItem onclick={() => undefined} class="flex items-center gap-2">
				<CopyIcon class="size-4" aria-hidden="true" />Duplicate
			</AppMenuItem>
			<AppMenuItem danger onclick={() => undefined} class="flex items-center gap-2">
				<Trash2Icon class="size-4" aria-hidden="true" />Delete
			</AppMenuItem>
		</AppMenu>
	</div>
</Story>
