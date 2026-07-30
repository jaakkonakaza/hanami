<script lang="ts">
	import { getScrollRegion } from './scroll-region.svelte';

	const region = getScrollRegion();
	let seen = $state('none');
</script>

<output>{seen}</output>
<button type="button" onclick={() => (seen = region?.node ? 'found' : 'missing')}>Probe</button>
<div style="height: 2000px">tall content</div>
