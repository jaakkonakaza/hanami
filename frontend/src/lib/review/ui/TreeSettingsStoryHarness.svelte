<script lang="ts">
	import { onDestroy, untrack } from 'svelte';
	import { persistedState } from '$lib/stores/persisted.svelte';
	import TreeSettings from './TreeSettings.svelte';
	import { TREE_SETTINGS_DEFAULTS, type TreeSettings as TreeSettingsValue } from './tree-settings';

	let {
		initial,
		emptyFileCount = 0
	}: { initial?: Partial<TreeSettingsValue>; emptyFileCount?: number } = $props();

	const settings = persistedState('storybook:tree-settings', TREE_SETTINGS_DEFAULTS, {
		initial: untrack(() => initial)
	});

	onDestroy(() => settings.dispose());
</script>

<div class="flex min-h-80 items-start justify-end bg-surface-100-900 p-6">
	<TreeSettings
		{settings}
		{emptyFileCount}
		onExpandAll={() => undefined}
		onCollapseAll={() => undefined}
		onCloseEmptyFiles={() => undefined}
	/>
</div>
