<script lang="ts">
	import {
		SaveStatusState,
		setSaveStatusState,
		type SaveStatus
	} from '$lib/stores/save-status.svelte';
	import SaveStatusIndicator from './SaveStatusIndicator.svelte';

	let { status }: { status: SaveStatus } = $props();
	const saveStatus = setSaveStatusState(new SaveStatusState());
	$effect(() => {
		saveStatus.value = status;
	});
</script>

<div class="rounded-xl bg-primary-200 p-4">
	<SaveStatusIndicator />
</div>
