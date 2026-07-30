<script lang="ts">
	import { onDestroy, onMount } from 'svelte';
	import { setToastState, ToastState } from '$lib/stores/toast.svelte';
	import AppToaster from './AppToaster.svelte';

	const toast = setToastState(new ToastState());

	onMount(() => {
		toast.success('Feedback sent', 'The student can now view the assessment.');
		toast.error('Save failed', 'Check your connection and try again.');
		toast.info('Draft restored');
	});
	onDestroy(() => toast.clear());
</script>

<div class="min-h-96 bg-surface-100-900 p-6">
	<p class="text-sm text-surface-700-300">
		Application content remains usable behind notifications.
	</p>
	<AppToaster />
</div>
