<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import ShortcutHelpDialog, { type Group } from './ShortcutHelpDialog.svelte';

	const groups: Group[] = [
		{
			title: 'Navigation',
			shortcuts: [
				{ label: 'Next file', alternatives: [{ key: 'ArrowDown' }] },
				{ label: 'Previous file', alternatives: [{ key: 'ArrowUp' }] },
				{
					label: 'Open file search',
					alternatives: [
						{ key: 'k', primary: true },
						{ key: 'p', primary: true }
					]
				}
			]
		},
		{
			title: 'Comments',
			shortcuts: [
				{ label: 'Add comment', alternatives: [{ key: 'm', primary: true, shift: true }] },
				{ label: 'Select a code region', alternatives: [] }
			]
		}
	];

	const { Story } = defineMeta({
		title: 'Components/Shortcut help dialog',
		component: ShortcutHelpDialog,
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Grouped shortcuts" asChild>
	<ShortcutHelpDialog title="Review shortcuts" {groups} onclose={() => undefined} />
</Story>
