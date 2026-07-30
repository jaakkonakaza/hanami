<script lang="ts">
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import { m } from '$lib/paraglide/messages';

	let { teacher = true }: { teacher?: boolean } = $props();
</script>

<div
	class="mx-auto w-full max-w-6xl space-y-8 p-4 md:p-8"
	aria-busy="true"
	aria-label={m.loading_page()}
	role="status"
>
	{#if teacher}<div class="grid grid-cols-2 gap-3 sm:grid-cols-5">
			{#each Array(5) as _, index (index)}<SkeletonBar
					class="h-[4.625rem] animate-pulse rounded-xl"
				/>{/each}
		</div>
		<section class="space-y-3">
			<SkeletonBar class="h-7 w-44 animate-pulse rounded" />
			<div
				class="hidden overflow-hidden rounded-xl border border-surface-200-800 md:block"
				aria-hidden="true"
			>
				<div
					class="grid grid-cols-[30%_repeat(6,minmax(0,1fr))_2.5rem] gap-3 border-b border-surface-200-800 p-4"
				>
					{#each Array(8) as _, index (index)}<SkeletonBar
							class="h-3 animate-pulse rounded"
							style={`width: ${index === 0 ? 55 : 70}%`}
						/>{/each}
				</div>
				{#each Array(6) as _, row (row)}
					<div
						class="grid grid-cols-[30%_repeat(6,minmax(0,1fr))_2.5rem] gap-3 border-b border-surface-200-800 p-4 last:border-0"
					>
						<SkeletonBar
							class="h-4 animate-pulse rounded"
							style={`width: ${58 + (row % 3) * 10}%`}
						/>
						{#each Array(7) as _, column (column)}<SkeletonBar
								class="h-4 w-8 animate-pulse rounded"
							/>{/each}
					</div>
				{/each}
			</div>
			<div
				class="divide-y divide-surface-200-800 overflow-hidden rounded-xl border border-surface-200-800 md:hidden"
				aria-hidden="true"
			>
				{#each Array(3) as _, row (row)}
					<div class="space-y-3 p-4">
						<div class="flex items-center justify-between gap-3">
							<SkeletonBar class="h-5 animate-pulse rounded" style={`width: ${58 + row * 8}%`} />
							<SkeletonBar class="size-4 shrink-0 animate-pulse rounded" />
						</div>
						<SkeletonBar class="h-4 w-28 animate-pulse rounded" />
						<div class="grid grid-cols-5 gap-2">
							{#each Array(5) as _, index (index)}
								<div class="space-y-1">
									<SkeletonBar
										class="h-3 animate-pulse rounded"
										style={`width: ${65 + (index % 2) * 20}%`}
									/>
									<SkeletonBar class="h-4 w-8 animate-pulse rounded" />
								</div>
							{/each}
						</div>
					</div>
				{/each}
			</div>
		</section>
	{:else}
		<div class="space-y-2">
			<SkeletonBar class="h-7 w-64 max-w-full animate-pulse rounded" />
			<SkeletonBar class="h-4 w-96 max-w-full animate-pulse rounded" />
		</div>
		<div class="grid gap-2 sm:grid-cols-[minmax(0,1fr)_12rem]">
			<SkeletonBar class="h-10 w-full animate-pulse rounded-lg" />
			<SkeletonBar class="h-10 w-full animate-pulse rounded-lg" />
		</div>
		{#each Array(3) as _, section (section)}
			<section class="space-y-2" aria-hidden="true">
				<SkeletonBar class="h-5 w-40 animate-pulse rounded" />
				<SkeletonBar class="h-32 w-full animate-pulse rounded-xl" />
			</section>
		{/each}
	{/if}
</div>
