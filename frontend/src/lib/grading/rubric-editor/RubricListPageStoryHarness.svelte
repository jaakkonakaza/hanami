<script lang="ts">
	import type { ComponentProps } from 'svelte';
	import { ToastState, setToastState } from '$lib/stores/toast.svelte';
	import RubricListPage from './RubricListPage.svelte';

	let props: ComponentProps<typeof RubricListPage> = $props();
	setToastState(new ToastState());
</script>

<RubricListPage {...props} />
