<script lang="ts">
	import ConfirmDialog from '$lib/components/ConfirmDialog.svelte';
	import { m } from '$lib/paraglide/messages';

	let {
		returnFocus,
		onconfirm,
		onclose
	}: {
		returnFocus: HTMLElement | null;
		onconfirm: () => void;
		onclose: () => void;
	} = $props();
</script>

<ConfirmDialog
	title={m.editor_delete_comment_title()}
	description={m.editor_delete_comment_confirm()}
	confirmLabel={m.common_delete()}
	danger
	{returnFocus}
	{onconfirm}
	{onclose}
/>
