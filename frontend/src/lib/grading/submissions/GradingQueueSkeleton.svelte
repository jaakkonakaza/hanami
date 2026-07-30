<script lang="ts">
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import { m } from '$lib/paraglide/messages';
</script>

<div
	class="mx-auto w-full max-w-6xl space-y-8 p-4 md:p-8"
	aria-busy="true"
	aria-label={m.loading_page()}
	role="status"
>
	<div class="grid grid-cols-2 gap-3 sm:grid-cols-5">
		{#each Array(5) as _, index (index)}<SkeletonBar
				class="h-[4.625rem] animate-pulse rounded-xl"
			/>{/each}
	</div>
	<div class="grid gap-2 lg:grid-cols-[minmax(0,1fr)_13rem_13rem]">
		<SkeletonBar class="h-10 w-full animate-pulse rounded-lg" />
		<SkeletonBar class="h-10 w-full animate-pulse rounded-lg" />
		<SkeletonBar class="h-10 w-full animate-pulse rounded-lg" />
	</div>
	<SkeletonBar class="h-4 w-36 animate-pulse rounded" />
	<div class="space-y-px overflow-hidden rounded-xl border border-surface-200-800">
		{#each Array(8) as _, index (index)}<SkeletonBar
				class="h-14 w-full animate-pulse"
				style={`animation-delay: ${index * 30}ms`}
			/>{/each}
	</div>
</div>
