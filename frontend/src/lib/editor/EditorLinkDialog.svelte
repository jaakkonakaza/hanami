<script lang="ts">
	import AppDialog from '$lib/components/AppDialog.svelte';
	import FormField from '$lib/components/FormField.svelte';
	import { m } from '$lib/paraglide/messages';
	import { btnPrimary } from '$lib/utils/tailwind';

	let {
		value,
		active,
		onvaluechange,
		onapply,
		onremove,
		onclose,
		error
	}: {
		value: string;
		active: boolean;
		onvaluechange: (value: string) => void;
		onapply: () => void;
		onremove: () => void;
		onclose: () => void;
		error: string;
	} = $props();

	function handleKeydown(event: KeyboardEvent) {
		if (
			event.key !== 'Enter' ||
			event.metaKey ||
			event.ctrlKey ||
			event.altKey ||
			event.shiftKey ||
			event.isComposing
		) {
			return;
		}
		event.preventDefault();
		onapply();
	}
</script>

<AppDialog
	{onclose}
	title={m.editor_link_title()}
	onDefaultAction={onapply}
	bodyClass="p-4"
	footerClass="flex items-center justify-between gap-2"
>
	<FormField id="editor-link-url" label={m.editor_link_url()} {error}>
		{#snippet children({ id, describedBy })}
			<input
				{id}
				type="url"
				{value}
				oninput={(event) => onvaluechange(event.currentTarget.value)}
				onkeydown={handleKeydown}
				placeholder="https://example.com"
				aria-invalid={error ? 'true' : undefined}
				aria-describedby={describedBy}
				class="input w-full bg-surface-50-950 px-3 py-2"
			/>
		{/snippet}
	</FormField>
	{#snippet footer()}
		{#if active}
			<button type="button" class="btn preset-tonal-error" onclick={onremove}>
				{m.editor_remove_link()}
			</button>
		{:else}
			<span></span>
		{/if}
		<div class="flex gap-2">
			<button type="button" class="btn preset-tonal" onclick={onclose}>{m.common_cancel()}</button>
			<button type="button" class={btnPrimary} onclick={onapply}>{m.editor_apply_link()}</button>
		</div>
	{/snippet}
</AppDialog>
