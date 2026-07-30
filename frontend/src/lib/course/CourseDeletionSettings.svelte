<script lang="ts">
	import Trash2Icon from '@lucide/svelte/icons/trash-2';
	import ActionHint from '$lib/components/ActionHint.svelte';
	import ConfirmDialog from '$lib/components/ConfirmDialog.svelte';
	import { m } from '$lib/paraglide/messages';
	import SettingsSectionHeading from './SettingsSectionHeading.svelte';

	let {
		courseName,
		busy,
		disabled,
		onDelete
	}: {
		courseName: string;
		busy: boolean;
		disabled: boolean;
		onDelete: () => Promise<void>;
	} = $props();
	let confirming = $state(false);
	let deleteButton = $state<HTMLButtonElement | null>(null);
</script>

<section
	class="scroll-mt-4 space-y-4 rounded-2xl border border-error-300-700 bg-error-50-950 p-5 md:p-6"
	aria-labelledby="settings-deletion"
>
	<SettingsSectionHeading
		id="settings-deletion"
		section="general"
		title={m.settings_deletion_title()}
		intro={m.settings_deletion_intro()}
	/>
	<button
		bind:this={deleteButton}
		type="button"
		class="btn preset-tonal-error"
		disabled={disabled || busy}
		aria-describedby={disabled ? 'settings-delete-hint' : undefined}
		onclick={() => (confirming = true)}
	>
		<Trash2Icon class="size-4" aria-hidden="true" />
		{m.settings_deletion_action()}
	</button>
	<ActionHint
		id="settings-delete-hint"
		message={m.settings_save_before_delete()}
		visible={disabled}
	/>
</section>

{#if confirming}
	<ConfirmDialog
		title={m.settings_deletion_confirm_title()}
		description={m.settings_deletion_confirm_body({ course: courseName })}
		confirmLabel={m.settings_deletion_action()}
		danger
		{busy}
		returnFocus={deleteButton}
		onconfirm={() => void onDelete()}
		onclose={() => (confirming = false)}
	/>
{/if}
