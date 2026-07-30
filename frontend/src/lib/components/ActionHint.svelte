<script lang="ts">
	let { id, message, visible }: { id: string; message: string; visible: boolean } = $props();
</script>

{#if visible}
	<p {id} class="text-xs text-warning-950 dark:text-warning-300" role="status">{message}</p>
{/if}
