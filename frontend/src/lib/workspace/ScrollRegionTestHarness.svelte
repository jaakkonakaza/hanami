<script lang="ts">
	import ScrollRegion from './ScrollRegion.svelte';
	import ScrollRegionProbe from './ScrollRegionProbe.svelte';
</script>

<div style="position: fixed; inset: 0; display: flex; flex-direction: column">
	<ScrollRegion class="region-under-test">
		<ScrollRegionProbe />
	</ScrollRegion>
</div>
