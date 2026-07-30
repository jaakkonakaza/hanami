<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import CheckIcon from '@lucide/svelte/icons/check';
	import FileCodeIcon from '@lucide/svelte/icons/file-code';
	import SearchPaletteDialog from './SearchPaletteDialog.svelte';
	import { cn } from '$lib/utils/tailwind';

	type Result = { id: string; name: string; path: string; selected?: boolean };

	const results: Result[] = [
		{ id: 'main', name: 'main.ts', path: 'src/main.ts', selected: true },
		{ id: 'graph', name: 'graph.ts', path: 'src/algorithms/graph.ts' },
		{ id: 'test', name: 'graph.test.ts', path: 'tests/graph.test.ts' }
	];

	const { Story } = defineMeta({
		title: 'Components/Search palette dialog',
		tags: ['autodocs'],
		parameters: { layout: 'fullscreen' }
	});
</script>

<Story name="Results" asChild>
	<SearchPaletteDialog
		title="Go to file"
		placeholder="Search submitted files"
		query=""
		items={results}
		key={(item) => item.id}
		optionIdPrefix="story-file-result"
		onSelect={() => undefined}
		onclose={() => undefined}
	>
		{#snippet header()}
			<p class="border-b border-surface-300-700 px-4 py-2 text-xs text-surface-600-400">
				3 submitted files
			</p>
		{/snippet}
		{#snippet row(item, index, context)}
			<button
				type="button"
				{...context.optionAttrs(index)}
				onpointerenter={() => context.setActive(index)}
				class={cn(
					'flex w-full items-center gap-3 rounded-xl p-2.5 text-left',
					index === context.activeIndex && 'bg-surface-200-800'
				)}
			>
				<FileCodeIcon class="size-4 shrink-0 text-surface-600-400" aria-hidden="true" />
				<span class="min-w-0 grow">
					<span class="block truncate text-sm font-medium">{item.name}</span>
					<span class="block truncate text-xs text-surface-600-400">{item.path}</span>
				</span>
				{#if item.selected}
					<CheckIcon class="size-4 shrink-0 text-primary-700-300" aria-label="Open file" />
				{/if}
			</button>
		{/snippet}
		{#snippet emptyState()}
			<div class="p-4 text-center text-sm text-surface-600-400" role="status">No files found</div>
		{/snippet}
		{#snippet footer()}
			<div class="px-3 py-2 text-center text-xs text-surface-600-400">
				Use ↑ and ↓ to navigate, Enter to open
			</div>
		{/snippet}
	</SearchPaletteDialog>
</Story>

<Story name="Empty" asChild>
	<SearchPaletteDialog
		title="Go to file"
		placeholder="Search submitted files"
		query="missing"
		items={[] as Result[]}
		key={(item) => item.id}
		optionIdPrefix="story-empty-result"
		onSelect={() => undefined}
		onclose={() => undefined}
	>
		{#snippet row()}{/snippet}
		{#snippet emptyState()}
			<div class="p-6 text-center text-sm text-surface-600-400" role="status">
				No submitted files match “missing”.
			</div>
		{/snippet}
	</SearchPaletteDialog>
</Story>
