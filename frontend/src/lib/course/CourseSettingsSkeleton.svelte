<script lang="ts">
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import { m } from '$lib/paraglide/messages';
	import ScrollRegion from '$lib/workspace/ScrollRegion.svelte';
</script>

<!-- Mirrors the loaded page's ConfigurationWorkspace shell (nested scroll region, rail gutter)
     so resolving the settings region does not shift the layout. -->
<div
	class="flex h-full min-h-0 flex-col"
	aria-busy="true"
	aria-label={m.loading_page()}
	role="status"
>
	<div class="flex min-h-0 flex-1 lg:pr-11">
		<ScrollRegion class="min-w-0 flex-1">
			{@render skeletonBody()}
		</ScrollRegion>
	</div>
</div>

{#snippet skeletonBody()}
	<div class="@container/settings-form w-full">
		<div
			class="mx-auto grid w-full max-w-6xl gap-6 px-4 pb-6 transition-[grid-template-columns] duration-200 ease-out motion-reduce:transition-none md:grid-cols-[3.5rem_minmax(0,1fr)] md:px-8 md:pb-10 @5xl/settings-form:grid-cols-[12rem_minmax(0,1fr)]"
		>
			<div
				class="mt-3 hidden space-y-2 rounded-xl border border-surface-300-700 p-2 md:block"
				aria-hidden="true"
			>
				{#each Array(6) as _, index (index)}
					<SkeletonBar
						class="h-9 animate-pulse rounded-lg"
						style={`width: ${72 + (index % 3) * 10}%`}
					/>
				{/each}
			</div>
			<div class="mt-3 space-y-6">
				{#each [3, 4, 2, 3, 2, 1] as rows, section (section)}
					<section
						class="space-y-5 rounded-2xl border border-surface-300-700 p-5 md:p-6"
						aria-hidden="true"
					>
						<div class="space-y-2">
							<SkeletonBar
								class="h-5 animate-pulse rounded"
								style={`width: ${28 + section * 5}%`}
							/><SkeletonBar class="h-3 w-2/3 animate-pulse rounded" />
						</div>
						<div class="grid gap-4 sm:grid-cols-2">
							{#each Array(rows) as _, index (index)}<div class="space-y-2">
									<SkeletonBar
										class="h-3 animate-pulse rounded"
										style={`width: ${35 + index * 8}%`}
									/><SkeletonBar class="h-10 w-full animate-pulse rounded-lg" />
								</div>{/each}
						</div>
					</section>
				{/each}
			</div>
		</div>
	</div>
{/snippet}
