<script lang="ts">
	import KeyRoundIcon from '@lucide/svelte/icons/key-round';
	import AppDialog from '$lib/components/AppDialog.svelte';
	import TokenForm from '$lib/auth/TokenForm.svelte';
	import { m } from '$lib/paraglide/messages';

	let {
		ltiFailed = false,
		aplusUrl = null,
		onclose,
		onsessionchanged
	}: {
		ltiFailed?: boolean;
		aplusUrl?: string | null;
		onclose?: () => void;
		onsessionchanged?: () => void;
	} = $props();
</script>

<AppDialog
	title={m.token_heading()}
	description={m.token_explanation()}
	{onclose}
	showClose={!!onclose}
	closeOnEscape={!!onclose}
	closeOnInteractOutside={!!onclose}
	bodyClass="space-y-4 p-8"
>
	{#snippet icon()}
		<KeyRoundIcon class="size-5 text-primary-500" />
	{/snippet}
	<TokenForm {ltiFailed} {aplusUrl} {onsessionchanged} />
</AppDialog>
