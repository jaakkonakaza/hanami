<script lang="ts">
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import { m } from '$lib/paraglide/messages';
</script>

<div
	class="mx-auto w-full max-w-4xl space-y-10 p-6 md:p-10"
	aria-busy="true"
	aria-label={m.loading_page()}
	role="status"
>
	<div class="space-y-3">
		<SkeletonBar class="h-20 w-full animate-pulse rounded-xl" />
		<SkeletonBar class="h-20 w-full animate-pulse rounded-xl" />
	</div>
	<section class="space-y-4">
		<SkeletonBar class="h-6 w-52 animate-pulse rounded" />
		<SkeletonBar class="h-4 w-32 animate-pulse rounded" />
		<div class="space-y-3 rounded-xl border border-surface-300-700 p-5">
			<SkeletonBar class="h-5 w-1/3 animate-pulse rounded" />
			<SkeletonBar class="h-4 w-full animate-pulse rounded" />
			<SkeletonBar class="h-4 w-5/6 animate-pulse rounded" />
			<SkeletonBar class="h-24 w-full animate-pulse rounded-lg" />
		</div>
	</section>
</div>
