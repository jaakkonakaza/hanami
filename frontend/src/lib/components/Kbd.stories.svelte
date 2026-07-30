<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import { shortcuts, type Shortcut } from '$lib/utils/keyboard-shortcuts';
	import Kbd from './Kbd.svelte';

	const displayedShortcuts: Array<{ label: string; shortcut: Shortcut }> = [
		{ label: 'Save', shortcut: shortcuts.save },
		{ label: 'Quick open', shortcut: shortcuts.quickOpen },
		{ label: 'Move up', shortcut: shortcuts.moveUp },
		{ label: 'Cancel', shortcut: shortcuts.cancel }
	];

	const { Story } = defineMeta({
		title: 'Components/Keyboard shortcut',
		component: Kbd,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="Shortcuts" asChild>
	<div class="grid gap-3 rounded-xl border border-surface-300-700 bg-surface-50-950 p-4">
		{#each displayedShortcuts as { label, shortcut } (label)}
			<div class="flex min-w-48 items-center justify-between gap-6 text-sm">
				<span>{label}</span>
				<Kbd {shortcut} class="rounded border border-surface-300-700 bg-surface-100-900 py-1" />
			</div>
		{/each}
	</div>
</Story>
