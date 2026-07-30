<script lang="ts">
	import { Toast } from '@skeletonlabs/skeleton-svelte';
	import XIcon from '@lucide/svelte/icons/x';
	import { getToastState } from '$lib/stores/toast.svelte';
	import { m } from '$lib/paraglide/messages';

	const { toaster } = getToastState();
</script>

<Toast.Group {toaster}>
	{#snippet children(t)}
		<Toast toast={t}>
			<Toast.Message>
				<Toast.Title>{t.title}</Toast.Title>
				{#if t.description}
					<Toast.Description>{t.description}</Toast.Description>
				{/if}
			</Toast.Message>
			<Toast.CloseTrigger aria-label={m.toast_close()}>
				<XIcon class="size-4" aria-hidden="true" />
			</Toast.CloseTrigger>
		</Toast>
	{/snippet}
</Toast.Group>
