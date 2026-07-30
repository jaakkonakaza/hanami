<script lang="ts">
	import AppDialog from '$lib/components/AppDialog.svelte';
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import { m } from '$lib/paraglide/messages';

	let { onclose, returnFocus }: { onclose: () => void; returnFocus?: HTMLElement | null } =
		$props();

	const rows = [0, 1, 2, 3, 4, 5];
</script>

<AppDialog
	title={m.students_switch()}
	titleHidden
	align="top"
	{onclose}
	{returnFocus}
	panelClass="max-h-[60vh]"
	bodyClass="flex min-h-0 flex-col overflow-hidden p-0"
>
	<div class="relative border-b border-surface-300-700 p-3">
		<SkeletonBar class="h-10 w-full animate-pulse rounded-lg" />
		<span class="sr-only" role="status">{m.students_switch_loading()}</span>
	</div>
	<ul class="flex flex-col gap-1 overflow-y-auto p-2" aria-hidden="true">
		{#each rows as row (row)}
			<li class="flex items-center gap-3 rounded-lg px-3 py-2.5">
				<SkeletonBar class="size-10 shrink-0 animate-pulse rounded-full" />
				<span class="min-w-0 flex-1 space-y-1.5">
					<SkeletonBar class="h-3.5 w-40 max-w-full animate-pulse rounded" />
					<SkeletonBar class="h-3 w-56 max-w-full animate-pulse rounded" />
				</span>
			</li>
		{/each}
	</ul>
</AppDialog>
