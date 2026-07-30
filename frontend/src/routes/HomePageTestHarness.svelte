<script lang="ts">
	import { createTokenGate } from '$lib/stores/token-gate.svelte';
	import HomePage from './+page.svelte';

	let { data } = $props();
	createTokenGate();
</script>

<HomePage {data} />
