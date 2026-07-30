<script lang="ts">
	import GradingWorkspaceSkeleton from './GradingWorkspaceSkeleton.svelte';

	let { filenames }: { filenames: string[] } = $props();
</script>

<div class="h-dvh bg-surface-50-950 p-4 md:p-6">
	<GradingWorkspaceSkeleton {filenames} />
</div>
