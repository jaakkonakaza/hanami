<script lang="ts">
	import ConfirmDialog from './ConfirmDialog.svelte';

	let {
		busy = false,
		withCombobox = false,
		withContenteditable = false,
		withTextarea = false,
		onconfirm = () => {}
	}: {
		busy?: boolean;
		withCombobox?: boolean;
		withContenteditable?: boolean;
		withTextarea?: boolean;
		onconfirm?: () => void;
	} = $props();
	let open = $state(false);
	let trigger = $state<HTMLButtonElement | null>(null);
</script>

<button bind:this={trigger} type="button" onclick={() => (open = true)}>Delete item</button>
<span data-testid="dialog-state">{open ? 'open' : 'closed'}</span>

{#if open}
	<ConfirmDialog
		title="Delete item?"
		confirmLabel="Delete"
		danger
		{busy}
		returnFocus={trigger}
		{onconfirm}
		onclose={() => (open = false)}
	>
		{#if withTextarea}
			<label>
				Details
				<textarea aria-label="Details"></textarea>
			</label>
		{/if}
		{#if withCombobox}
			<label>
				Option
				<input
					role="combobox"
					aria-label="Option"
					aria-controls="dialog-options"
					aria-expanded="false"
				/>
			</label>
			<div id="dialog-options" role="listbox" hidden></div>
		{/if}
		{#if withContenteditable}
			<div contenteditable role="textbox" aria-label="Comment" tabindex="0"></div>
		{/if}
	</ConfirmDialog>
{/if}
