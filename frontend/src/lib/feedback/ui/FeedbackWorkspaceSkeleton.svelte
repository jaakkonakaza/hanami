<script lang="ts">
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import { m } from '$lib/paraglide/messages';
</script>

<div class="space-y-4 p-4" aria-label={m.loading_page()} role="status">
	<SkeletonBar class="h-10 w-full rounded-lg" />
	<div class="space-y-2">
		{#each Array(7) as _, index (index)}
			<div class="flex items-center gap-3 rounded-lg p-2" aria-hidden="true">
				<SkeletonBar
					class="size-9 shrink-0 animate-pulse rounded-full"
					style={`animation-delay: ${index * 35}ms`}
				/>
				<div class="min-w-0 flex-1 space-y-2">
					<SkeletonBar
						class="h-3.5 animate-pulse rounded"
						style={`width: ${66 + (index % 3) * 8}%; animation-delay: ${index * 35}ms`}
					/>
					<SkeletonBar
						class="h-2.5 w-[42%] animate-pulse rounded"
						style={`animation-delay: ${index * 35}ms`}
					/>
				</div>
			</div>
		{/each}
	</div>
</div>
