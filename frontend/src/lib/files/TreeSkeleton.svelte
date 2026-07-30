<script lang="ts">
	import Bar from '$lib/components/SkeletonBar.svelte';
	import { m } from '$lib/paraglide/messages';

	type Trailing = 'none' | 'versions' | 'status';

	const PATTERN: { depth: number; width: number; trailing: Trailing }[] = [
		{ depth: 0, width: 12, trailing: 'none' },
		{ depth: 1, width: 10, trailing: 'status' },
		{ depth: 2, width: 8, trailing: 'versions' },
		{ depth: 2, width: 12, trailing: 'status' },
		{ depth: 1, width: 11, trailing: 'none' },
		{ depth: 2, width: 9, trailing: 'versions' },
		{ depth: 2, width: 7, trailing: 'status' },
		{ depth: 0, width: 13, trailing: 'none' },
		{ depth: 1, width: 9, trailing: 'status' },
		{ depth: 2, width: 11, trailing: 'none' }
	];

	let { rows = 40 }: { rows?: number } = $props();

	const items = $derived(Array.from({ length: rows }, (_, i) => PATTERN[i % PATTERN.length]));
</script>

<div class="h-full min-h-full w-full overflow-hidden" role="status" aria-label={m.loading_files()}>
	<span class="sr-only">{m.loading_files()}</span>
	<ul class="w-full animate-pulse list-none py-1 pr-3 pl-1" aria-hidden="true">
		{#each items as item, i (i)}
			<li class="min-w-0" style:padding-left={`${item.depth * 0.75}rem`}>
				<div class="flex min-h-6 min-w-0 items-center gap-1.5 rounded-md px-2 py-0.5">
					<Bar as="span" class="size-4 shrink-0 rounded-sm" />
					<Bar as="span" class="h-3.5 min-w-0 rounded" style={`width: ${item.width}ch`} />
					<span class="grow"></span>
					{#if item.trailing === 'versions'}
						<Bar as="span" class="h-5 w-11 shrink-0 rounded-full" />
					{:else if item.trailing === 'status'}
						<Bar as="span" class="size-2.5 shrink-0 rounded-full" />
					{/if}
				</div>
			</li>
		{/each}
	</ul>
</div>
