<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import FileCode2Icon from '@lucide/svelte/icons/file-code-2';
	import SettingsToggleRow from './SettingsToggleRow.svelte';

	const { Story } = defineMeta({
		title: 'Components/Settings toggle row',
		component: SettingsToggleRow,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Grouped options" asChild>
	<div
		class="w-[32rem] max-w-[90vw] divide-y divide-surface-300-700 overflow-hidden rounded-2xl bg-surface-100-900"
	>
		<SettingsToggleRow
			id="story-comment-rail"
			label="Show comments in a side rail"
			hint="On large screens, code scrolling keeps the comment rail aligned."
			checked
			onCheckedChange={() => undefined}
		/>
		<SettingsToggleRow
			id="story-markdown-mode"
			label="Markdown mode"
			hint="Edit feedback comments as Markdown instead of using the formatting toolbar."
			checked={false}
			onCheckedChange={() => undefined}
		>
			{#snippet icon()}<FileCode2Icon class="size-4" aria-hidden="true" />{/snippet}
		</SettingsToggleRow>
		<SettingsToggleRow
			id="story-unavailable-preference"
			label="Unavailable preference"
			hint="This option is unavailable until the course has been saved."
			checked={false}
			disabled
			onCheckedChange={() => undefined}
		/>
	</div>
</Story>
