<script lang="ts">
	import type { ComponentProps } from 'svelte';
	import { ToastState, setToastState } from '$lib/stores/toast.svelte';
	import GradingSubmissionsPage from './GradingSubmissionsPage.svelte';

	let props: ComponentProps<typeof GradingSubmissionsPage> = $props();
	setToastState(new ToastState());
</script>

<GradingSubmissionsPage {...props} />
