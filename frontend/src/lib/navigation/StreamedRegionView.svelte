<script lang="ts" generics="T">
	import { untrack, type Snippet } from 'svelte';
	import type { StreamedRegionSource } from './streamed-region';

	let {
		source,
		pending,
		children,
		error
	}: {
		source: StreamedRegionSource<T> | undefined;
		pending: Snippet;
		children: Snippet<[T]>;
		error: Snippet<[string | undefined]>;
	} = $props();

	let currentSource = $state.raw(untrack(() => source));
	$effect.pre(() => {
		if (source) currentSource = source;
	});
</script>

{#if currentSource}
	{#if currentSource.result}
		{#if currentSource.result.ok}
			{@render children(currentSource.result.value)}
		{:else}
			{@render error(currentSource.result.requestId)}
		{/if}
	{:else}
		{#await currentSource.promise}
			{@render pending()}
		{:then result}
			{#if result.ok}
				{@render children(result.value)}
			{:else}
				{@render error(result.requestId)}
			{/if}
		{/await}
	{/if}
{/if}
