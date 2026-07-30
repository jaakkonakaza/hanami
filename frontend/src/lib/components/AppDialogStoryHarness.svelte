<script lang="ts">
	import AppDialog from './AppDialog.svelte';

	let open = $state(false);
	let trigger = $state<HTMLButtonElement | null>(null);
</script>

<button bind:this={trigger} type="button" class="btn preset-tonal" onclick={() => (open = true)}>
	Open dialog
</button>

{#if open}
	<AppDialog
		title="Submission details"
		showClose
		returnFocus={trigger}
		onclose={() => (open = false)}
		bodyClass="space-y-4 p-5"
	>
		<p class="text-sm text-surface-700-300">
			Check the selected file and submission time before continuing.
		</p>
	</AppDialog>
{/if}
