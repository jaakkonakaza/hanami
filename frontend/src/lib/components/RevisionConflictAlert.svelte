<script lang="ts">
	import Alert from '$lib/components/Alert.svelte';
	import { m } from '$lib/paraglide/messages';

	let {
		onreload,
		title = m.revision_conflict_title(),
		body = m.revision_conflict_body()
	}: {
		onreload: () => void;
		title?: string;
		body?: string;
	} = $props();
</script>

<Alert tone="warning" class="shadow-lg">
	<div class="grid gap-3 sm:grid-cols-[minmax(0,1fr)_auto] sm:items-center">
		<div class="min-w-0">
			<p class="font-medium">{title}</p>
			<p>{body}</p>
		</div>
		<button
			type="button"
			class="btn w-fit shrink-0 preset-tonal btn-sm sm:justify-self-end"
			onclick={onreload}
		>
			{m.revision_conflict_reload()}
		</button>
	</div>
</Alert>
