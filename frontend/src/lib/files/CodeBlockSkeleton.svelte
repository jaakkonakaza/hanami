<script lang="ts">
	// Fixed geometry keeps the server and client markup identical.
	import Bar from '$lib/components/SkeletonBar.svelte';

	const PATTERN: { indent: number; tokens: number[] }[] = [
		{ indent: 0, tokens: [6, 12, 4] },
		{ indent: 2, tokens: [5, 16] },
		{ indent: 2, tokens: [9, 6, 11] },
		{ indent: 4, tokens: [14, 5] },
		{ indent: 4, tokens: [7, 18, 4] },
		{ indent: 2, tokens: [3] },
		{ indent: 0, tokens: [] },
		{ indent: 0, tokens: [10, 8] },
		{ indent: 2, tokens: [12, 4, 9] },
		{ indent: 2, tokens: [6, 15] },
		{ indent: 4, tokens: [11, 7] },
		{ indent: 4, tokens: [8, 5, 6] },
		{ indent: 2, tokens: [3] },
		{ indent: 0, tokens: [5] }
	];

	let { lines = 12 }: { lines?: number } = $props();

	const rows = $derived(Array.from({ length: lines }, (_, i) => PATTERN[i % PATTERN.length]));
</script>

<div class="animate-pulse py-4 pr-4 font-mono text-sm" aria-hidden="true">
	{#each rows as row, i (i)}
		<div class="flex items-center" style="height: calc(var(--code-line-height) * 1em)">
			<span
				class="flex shrink-0 justify-end"
				style="width: var(--code-gutter-width); min-width: var(--code-gutter-width); margin-right: var(--code-gutter-gap);"
			>
				<Bar as="span" class="h-3 rounded-sm" style="width: {i < 9 ? 1 : 2}ch" />
			</span>
			<span class="flex items-center gap-[1ch]" style:padding-left="{row.indent}ch">
				{#each row.tokens as width, j (j)}
					<Bar as="span" class="h-3 rounded-sm" style="width: {width}ch" />
				{/each}
			</span>
		</div>
	{/each}
</div>
