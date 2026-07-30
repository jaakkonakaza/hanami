<script lang="ts">
	import AppDrawer from './AppDrawer.svelte';

	let open = $state(false);
</script>

<button type="button" onclick={() => (open = true)}>Open drawer</button>
<span data-testid="drawer-state">{open ? 'open' : 'closed'}</span>

<AppDrawer bind:open title="Test drawer">
	<button type="button">Drawer action</button>
</AppDrawer>
