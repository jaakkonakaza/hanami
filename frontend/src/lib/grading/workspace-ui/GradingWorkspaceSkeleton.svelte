<script lang="ts">
	import FileCardShell from '$lib/files/FileCardShell.svelte';
	import SkeletonBar from '$lib/components/SkeletonBar.svelte';
	import { m } from '$lib/paraglide/messages';

	let { filenames }: { filenames: string[] } = $props();

	const shells = $derived(filenames.length > 0 ? filenames : [null]);
</script>

<div class="grow space-y-4 overflow-hidden" aria-busy="true">
	<span class="sr-only" role="status">{m.grading_loading_code()}</span>
	<div class="rounded-xl border border-surface-300-700 p-4" aria-hidden="true">
		<SkeletonBar class="h-[1.25rem] w-56 max-w-full animate-pulse rounded" />
	</div>
	{#each shells as filename, index (index)}
		<FileCardShell
			filename={filename ?? ''}
			titleSkeleton={filename === null}
			collapsed={false}
			onToggleCollapse={() => undefined}
			loading
			headerClass="top-0"
		/>
	{/each}
</div>
