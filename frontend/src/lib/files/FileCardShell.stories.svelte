<script module lang="ts">
	import { defineMeta } from '@storybook/addon-svelte-csf';
	import MoreVerticalIcon from '@lucide/svelte/icons/ellipsis-vertical';
	import FileCardShell from './FileCardShell.svelte';

	const { Story } = defineMeta({
		title: 'Files/File card shell',
		component: FileCardShell,
		tags: ['autodocs'],
		parameters: { layout: 'centered' }
	});
</script>

<Story name="States" asChild>
	<div class="grid w-[48rem] max-w-[94vw] gap-5">
		<FileCardShell
			filename="src/parser.py"
			collapsed={false}
			highlighted
			onToggleCollapse={() => undefined}
		>
			{#snippet metadata()}
				<span class="text-xs text-surface-700-300">Python · 42 lines</span>
			{/snippet}
			{#snippet actions()}
				<button
					type="button"
					class="touch-target btn-icon preset-tonal btn-icon-sm"
					aria-label="Open file menu"
					title="Open file menu"
				>
					<MoreVerticalIcon class="size-4" aria-hidden="true" />
				</button>
			{/snippet}
			{#snippet body()}
				<pre class="overflow-auto bg-surface-100-900 p-4 font-mono text-xs"><code
						>def parse(tokens):
    return Parser(tokens).run()</code
					></pre>
			{/snippet}
		</FileCardShell>

		<FileCardShell
			filename="tests/test_parser.py"
			collapsed={false}
			loading
			onToggleCollapse={() => undefined}
		/>

		<FileCardShell
			filename="src/deferred.py"
			collapsed={false}
			deferred
			onToggleCollapse={() => undefined}
		/>

		<FileCardShell filename="README.md" collapsed onToggleCollapse={() => undefined} />
	</div>
</Story>
