<script lang="ts">
	import FileCardShell from './FileCardShell.svelte';
</script>

<div data-testid="file-card-scroll-region" class="h-52 overflow-y-auto">
	<div class="h-16" aria-hidden="true"></div>
	<FileCardShell
		filename="src/parser.py"
		collapsed={false}
		highlighted
		onToggleCollapse={() => undefined}
	>
		{#snippet body()}
			<div class="h-96 p-4">File contents</div>
		{/snippet}
	</FileCardShell>
	<div class="h-64" aria-hidden="true"></div>
</div>
