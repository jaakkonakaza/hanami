<script lang="ts">
	import { invalidate } from '$app/navigation';
	import Alert from '$lib/components/Alert.svelte';
	import { m } from '$lib/paraglide/messages';

	let { dependency, requestId }: { dependency: string; requestId?: string } = $props();
</script>

<Alert tone="error" class="mx-auto my-8 max-w-lg">
	<div class="grid gap-3 sm:grid-cols-[minmax(0,1fr)_auto] sm:items-center">
		<div class="min-w-0">
			<p>{m.region_load_error()}</p>
			{#if requestId}
				<p class="mt-1 font-mono text-xs">{m.error_request_id({ requestId })}</p>
			{/if}
		</div>
		<button
			type="button"
			class="btn w-fit shrink-0 preset-tonal btn-sm sm:justify-self-end"
			onclick={() => void invalidate(dependency)}
		>
			{m.common_retry()}
		</button>
	</div>
</Alert>
