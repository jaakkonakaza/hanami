<script lang="ts">
	import LoaderIcon from '@lucide/svelte/icons/loader';
	import SaveIcon from '@lucide/svelte/icons/save';
	import Undo2Icon from '@lucide/svelte/icons/undo-2';
	import type { ManualSaveControls } from '$lib/utils/manual-save.svelte';
	import { m } from '$lib/paraglide/messages';
	import { navbarPrimaryButton, navbarSecondaryButton } from '$lib/utils/tailwind';

	let {
		state,
		formValid = true,
		disabled = false,
		saveLabel = m.common_save(),
		discardLabel = m.common_discard()
	}: {
		state: ManualSaveControls;
		formValid?: boolean;
		disabled?: boolean;
		saveLabel?: string;
		discardLabel?: string;
	} = $props();
</script>

<div class="flex shrink-0 items-center gap-2">
	<div class="sr-only text-xs text-surface-900 lg:not-sr-only" aria-live="polite">
		{#if state.saving}
			<span class="inline-flex items-center gap-1">
				<LoaderIcon class="size-3.5 animate-spin" />
				{m.common_saving()}
			</span>
		{:else if state.status === 'error'}
			{m.common_save_failed()}
		{:else if state.dirty}
			{m.common_unsaved_changes()}
		{:else if state.status === 'saved'}
			{m.common_saved()}
		{/if}
	</div>
	<button
		type="button"
		class={navbarSecondaryButton}
		disabled={disabled || !state.dirty || state.saving}
		onclick={() => state.discard()}
		aria-label={discardLabel}
		title={discardLabel}
	>
		<Undo2Icon class="size-4" aria-hidden="true" />
		<span class="hidden min-[480px]:inline">{discardLabel}</span>
	</button>
	<button
		type="button"
		class={navbarPrimaryButton}
		disabled={disabled || !state.dirty || state.saving || !formValid}
		onclick={() => void state.save()}
		aria-label={saveLabel}
		title={saveLabel}
	>
		{#if state.saving}<LoaderIcon class="size-4 animate-spin" />{:else}<SaveIcon
				class="size-4"
			/>{/if}
		<span class="hidden min-[480px]:inline">{saveLabel}</span>
	</button>
</div>
