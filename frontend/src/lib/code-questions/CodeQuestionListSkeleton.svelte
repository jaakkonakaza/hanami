<script lang="ts">
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import { m } from '$lib/paraglide/messages';

	let { staff }: { staff: boolean } = $props();
</script>

<div
	class={staff
		? 'mx-auto w-full max-w-6xl space-y-4 p-4 md:p-8'
		: 'mx-auto w-full max-w-4xl space-y-4 p-6 md:p-10'}
	aria-busy="true"
	aria-label={m.loading_page()}
	role="status"
>
	{#if staff}
		<div class="overflow-hidden rounded-xl border border-surface-300-700">
			<div class="hidden md:block">
				<SkeletonBar class="h-11 w-full animate-pulse rounded-none" />
				{#each Array(6) as _, index (index)}
					<SkeletonBar
						class="h-14 w-full animate-pulse rounded-none border-t border-surface-200-800"
						style={`animation-delay: ${index * 30}ms`}
					/>
				{/each}
			</div>
			<div class="divide-y divide-surface-200-800 md:hidden">
				{#each Array(4) as _, index (index)}
					<div class="space-y-3 p-4">
						<SkeletonBar
							class="h-4 w-1/3 animate-pulse rounded"
							style={`animation-delay: ${index * 30}ms`}
						/>
						<SkeletonBar class="h-5 w-2/3 animate-pulse rounded" />
						<div class="grid grid-cols-2 gap-3">
							<SkeletonBar class="h-10 w-full animate-pulse rounded" />
							<SkeletonBar class="h-10 w-full animate-pulse rounded" />
						</div>
						<SkeletonBar class="h-9 w-full animate-pulse rounded" />
					</div>
				{/each}
			</div>
		</div>
	{:else}
		<div class="flex justify-end">
			<SkeletonBar class="h-10 w-36 animate-pulse rounded-lg" />
		</div>
		<div class="grid gap-3 sm:grid-cols-2">
			{#each Array(4) as _, index (index)}
				<div class="space-y-3 rounded-lg border border-surface-300-700 bg-surface-50-950 p-4">
					<SkeletonBar
						class="h-5 w-2/3 animate-pulse rounded"
						style={`animation-delay: ${index * 30}ms`}
					/>
					<SkeletonBar class="h-3 w-1/2 animate-pulse rounded" />
					<SkeletonBar class="h-4 w-1/3 animate-pulse rounded" />
				</div>
			{/each}
		</div>
	{/if}
</div>
