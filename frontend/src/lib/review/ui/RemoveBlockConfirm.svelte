<script lang="ts">
	import AppDialog from '$lib/components/AppDialog.svelte';
	import { btnPrimary, cn } from '$lib/utils/tailwind';
	import { m } from '$lib/paraglide/messages';

	let {
		title,
		body,
		onKeepComments,
		onDeleteComments,
		onCancel
	}: {
		title: string;
		body: string;
		onKeepComments: () => void;
		onDeleteComments: () => void;
		onCancel: () => void;
	} = $props();
</script>

<AppDialog
	{title}
	description={body}
	onclose={onCancel}
	onDefaultAction={onKeepComments}
	footerClass="flex flex-col gap-2"
>
	{#snippet footer()}
		<button type="button" onclick={onKeepComments} class={cn(btnPrimary, 'w-full justify-center')}>
			{m.composer_remove_keep()}
		</button>
		<button
			type="button"
			onclick={onDeleteComments}
			class="btn w-full justify-center preset-tonal-error"
		>
			{m.composer_remove_delete()}
		</button>
		<button type="button" onclick={onCancel} class="btn w-full justify-center preset-tonal">
			{m.common_cancel()}
		</button>
	{/snippet}
</AppDialog>
